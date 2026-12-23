#import <AppKit/AppKit.h>
#import <Foundation/Foundation.h>
#import <MediaPlayer/MediaPlayer.h>
#include <math.h>

typedef void (*CommandHandler)(int command, int64_t value);
typedef void (*ThemeHandler)(void);

// 与 MacOsBridge.kt 中 MacOsMediaCommand 保持一致
enum {
    CMD_PLAY = 1,
    CMD_PAUSE = 2,
    CMD_TOGGLE = 3,
    CMD_NEXT = 4,
    CMD_PREVIOUS = 5,
    CMD_SEEK = 6
};

static const NSUInteger kMaxArtworkBytes = 10 * 1024 * 1024;
static const CGFloat kLayoutEpsilon = 0.25;

// 媒体中心与主题通知状态均在主队列串行访问
static NSMutableDictionary<NSNumber *, id> *targets = nil;
static NSArray<MPRemoteCommand *> *commands = nil;
static NSString *currentArtworkUrl = nil;
static MPMediaItemArtwork *currentArtwork = nil;
static NSURLSessionDataTask *artworkTask = nil;
static uint64_t artworkGeneration = 0;

static id themeObserver = nil;
static ThemeHandler currentThemeHandler = NULL;

static double windowButtonsStartX = 0.0;
static double windowButtonsBarHeight = 0.0;
static BOOL windowButtonsEnabled = NO;
static CGFloat cachedButtonSpacing = 0.0;
static NSMutableArray *windowButtonObservers = nil;

static NSURLSession *artworkSession(void) {
    static NSURLSession *session = nil;
    static dispatch_once_t onceToken;
    dispatch_once(&onceToken, ^{
        NSURLSessionConfiguration *config = [NSURLSessionConfiguration ephemeralSessionConfiguration];
        config.timeoutIntervalForRequest = 10.0;
        config.timeoutIntervalForResource = 15.0;
        config.URLCache = nil;
        session = [NSURLSession sessionWithConfiguration:config];
    });
    return session;
}

static void bindCommands(CommandHandler handler) {
    if (targets || !handler) return;
    MPRemoteCommandCenter *center = MPRemoteCommandCenter.sharedCommandCenter;
    commands = @[
        center.playCommand,
        center.pauseCommand,
        center.togglePlayPauseCommand,
        center.nextTrackCommand,
        center.previousTrackCommand,
        center.changePlaybackPositionCommand
    ];
    targets = [NSMutableDictionary dictionary];
    for (int command = CMD_PLAY; command <= CMD_SEEK; command++) {
        MPRemoteCommand *remote = commands[command - 1];
        remote.enabled = YES;
        targets[@(command)] = [remote addTargetWithHandler:^MPRemoteCommandHandlerStatus(MPRemoteCommandEvent *event) {
            int64_t value = 0;
            if (command == CMD_SEEK) {
                value = (int64_t)(((MPChangePlaybackPositionCommandEvent *)event).positionTime * 1000);
            }
            handler(command, value);
            return MPRemoteCommandHandlerStatusSuccess;
        }];
    }
}

static void applyArtwork(NSData *data, uint64_t generation) {
    if (!data || data.length == 0 || data.length > kMaxArtworkBytes) return;
    NSImage *image = [[NSImage alloc] initWithData:data];
    if (!image || image.size.width <= 0 || image.size.height <= 0) return;
    CGSize bounds = image.size;
    MPMediaItemArtwork *artwork = [[MPMediaItemArtwork alloc] initWithBoundsSize:bounds
        requestHandler:^NSImage * _Nonnull(__unused CGSize size) {
            return image;
        }];
    dispatch_async(dispatch_get_main_queue(), ^{
        if (generation != artworkGeneration || !targets) return;
        currentArtwork = artwork;
        NSMutableDictionary *info = [MPNowPlayingInfoCenter.defaultCenter.nowPlayingInfo mutableCopy];
        if (info) {
            info[MPMediaItemPropertyArtwork] = artwork;
            MPNowPlayingInfoCenter.defaultCenter.nowPlayingInfo = info;
        }
    });
}

static void loadArtworkAsync(NSString *urlString) {
    [artworkTask cancel];
    artworkTask = nil;
    artworkGeneration++;
    currentArtwork = nil;
    currentArtworkUrl = [urlString copy];
    if (urlString.length == 0) return;

    uint64_t generation = artworkGeneration;
    NSURL *url = [urlString hasPrefix:@"/"] ? [NSURL fileURLWithPath:urlString] : [NSURL URLWithString:urlString];
    if (!url) return;

    if (url.isFileURL) {
        dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
            NSData *data = [NSData dataWithContentsOfURL:url options:NSDataReadingMappedIfSafe error:nil];
            applyArtwork(data, generation);
        });
        return;
    }

    NSString *scheme = url.scheme.lowercaseString;
    if (![scheme isEqualToString:@"http"] && ![scheme isEqualToString:@"https"]) return;

    NSURLSessionDataTask *task = [artworkSession() dataTaskWithURL:url
        completionHandler:^(NSData *data, NSURLResponse *response, NSError *error) {
            if (error || !data) return;
            if ([response isKindOfClass:[NSHTTPURLResponse class]] && ((NSHTTPURLResponse *)response).statusCode >= 400) {
                return;
            }
            applyArtwork(data, generation);
        }];
    artworkTask = task;
    [task resume];
}

void media_clear(void) {
    dispatch_async(dispatch_get_main_queue(), ^{
        [artworkTask cancel];
        artworkTask = nil;
        artworkGeneration++;
        currentArtworkUrl = nil;
        currentArtwork = nil;
        if (targets) {
            for (NSNumber *key in targets) {
                MPRemoteCommand *remote = commands[key.intValue - 1];
                [remote removeTarget:targets[key]];
                remote.enabled = NO;
            }
            targets = nil;
            commands = nil;
        }
        MPNowPlayingInfoCenter.defaultCenter.playbackState = MPNowPlayingPlaybackStateStopped;
        MPNowPlayingInfoCenter.defaultCenter.nowPlayingInfo = nil;
    });
}

void media_update(CommandHandler handler, const char *title, const char *artist,
                  const char *artwork, int64_t position, int64_t duration, int playing) {
    @autoreleasepool {
        NSString *song = title ? ([NSString stringWithUTF8String:title] ?: @"") : @"";
        NSString *singer = artist ? ([NSString stringWithUTF8String:artist] ?: @"") : @"";
        NSString *cover = artwork ? ([NSString stringWithUTF8String:artwork] ?: @"") : @"";
        dispatch_async(dispatch_get_main_queue(), ^{
            bindCommands(handler);
            if (!currentArtworkUrl || ![currentArtworkUrl isEqualToString:cover]) {
                loadArtworkAsync(cover);
            }
            NSMutableDictionary *info = [@{
                MPMediaItemPropertyTitle: song,
                MPMediaItemPropertyArtist: singer,
                MPMediaItemPropertyPlaybackDuration: @(duration > 0 ? duration / 1000.0 : 0.0),
                MPNowPlayingInfoPropertyElapsedPlaybackTime: @(position > 0 ? position / 1000.0 : 0.0),
                MPNowPlayingInfoPropertyPlaybackRate: @(playing ? 1.0 : 0.0)
            } mutableCopy];
            if (currentArtwork) {
                info[MPMediaItemPropertyArtwork] = currentArtwork;
            }
            MPNowPlayingInfoCenter *center = MPNowPlayingInfoCenter.defaultCenter;
            center.nowPlayingInfo = info;
            center.playbackState = playing ? MPNowPlayingPlaybackStatePlaying : MPNowPlayingPlaybackStatePaused;
        });
    }
}

void theme_observe(ThemeHandler handler) {
    dispatch_async(dispatch_get_main_queue(), ^{
        NSDistributedNotificationCenter *center = [NSDistributedNotificationCenter defaultCenter];
        if (themeObserver) {
            [center removeObserver:themeObserver];
            themeObserver = nil;
        }
        currentThemeHandler = handler;
        if (!handler) return;
        themeObserver = [center addObserverForName:@"AppleInterfaceThemeChangedNotification"
                                            object:nil
                                             queue:[NSOperationQueue mainQueue]
                                        usingBlock:^(__unused NSNotification *note) {
            ThemeHandler cb = currentThemeHandler;
            if (cb) cb();
        }];
    });
}

void theme_unobserve(void) {
    dispatch_async(dispatch_get_main_queue(), ^{
        currentThemeHandler = NULL;
        if (themeObserver) {
            [[NSDistributedNotificationCenter defaultCenter] removeObserver:themeObserver];
            themeObserver = nil;
        }
    });
}

static BOOL nearlyEqual(CGFloat a, CGFloat b) {
    return fabs(a - b) <= kLayoutEpsilon;
}

// 仅作用于启用全尺寸内容且标题栏透明的主窗口，跳过全屏态与附属小窗
static BOOL isTargetWindow(NSWindow *window) {
    if (!window) return NO;
    NSWindowStyleMask mask = window.styleMask;
    if ((mask & NSWindowStyleMaskFullSizeContentView) == 0) return NO;
    if ((mask & NSWindowStyleMaskFullScreen) != 0) return NO;
    return window.titlebarAppearsTransparent;
}

static void applyWindowButtonsLayout(NSWindow *window) {
    if (!windowButtonsEnabled || windowButtonsBarHeight <= 0.0) return;
    if (!isTargetWindow(window)) return;

    NSButton *closeBtn = [window standardWindowButton:NSWindowCloseButton];
    NSButton *miniBtn = [window standardWindowButton:NSWindowMiniaturizeButton];
    NSButton *zoomBtn = [window standardWindowButton:NSWindowZoomButton];
    if (!closeBtn || !miniBtn || !zoomBtn) return;

    NSView *titlebarView = closeBtn.superview;
    NSView *container = titlebarView.superview;
    if (!titlebarView || !container) return;

    CGFloat windowHeight = NSHeight(window.frame);
    CGFloat barHeight = (CGFloat)windowButtonsBarHeight;
    CGFloat buttonHeight = NSHeight(closeBtn.frame);
    if (windowHeight <= 0.0 || buttonHeight <= 0.0) return;

    CGFloat spacingAB = NSMinX(miniBtn.frame) - NSMinX(closeBtn.frame);
    CGFloat spacingBC = NSMinX(zoomBtn.frame) - NSMinX(miniBtn.frame);
    if (spacingAB > 0.0 && fabs(spacingAB - spacingBC) <= 0.5) {
        cachedButtonSpacing = spacingAB;
    }
    CGFloat spacing = cachedButtonSpacing > 0.0 ? cachedButtonSpacing : spacingAB;
    if (spacing <= 0.0) return;

    NSRect cf = container.frame;
    CGFloat targetContainerY = windowHeight - barHeight;
    if (!nearlyEqual(NSHeight(cf), barHeight) || !nearlyEqual(NSMinY(cf), targetContainerY)) {
        cf.size.height = barHeight;
        cf.origin.y = targetContainerY;
        container.frame = cf;
    }

    CGFloat startX = (CGFloat)windowButtonsStartX;
    CGFloat y = (barHeight - buttonHeight) / 2.0;
    NSArray<NSButton *> *buttons = @[closeBtn, miniBtn, zoomBtn];
    for (NSUInteger i = 0; i < buttons.count; i++) {
        NSButton *btn = buttons[i];
        CGFloat targetX = startX + spacing * i;
        NSPoint origin = btn.frame.origin;
        if (!nearlyEqual(origin.x, targetX) || !nearlyEqual(origin.y, y)) {
            [btn setFrameOrigin:NSMakePoint(targetX, y)];
        }
    }
}

void window_buttons_layout(double startX, double barHeight) {
    dispatch_async(dispatch_get_main_queue(), ^{
        windowButtonsStartX = startX;
        windowButtonsBarHeight = barHeight;
        windowButtonsEnabled = YES;

        if (!windowButtonObservers) {
            NSNotificationCenter *center = [NSNotificationCenter defaultCenter];
            NSArray<NSNotificationName> *names = @[
                NSWindowDidResizeNotification,
                NSWindowDidEndLiveResizeNotification,
                NSWindowDidExitFullScreenNotification,
                NSWindowDidBecomeKeyNotification,
                NSWindowDidResignKeyNotification,
                NSWindowDidBecomeMainNotification,
                NSWindowDidUpdateNotification
            ];
            windowButtonObservers = [NSMutableArray arrayWithCapacity:names.count];
            for (NSNotificationName name in names) {
                id token = [center addObserverForName:name
                                               object:nil
                                                queue:[NSOperationQueue mainQueue]
                                           usingBlock:^(NSNotification *note) {
                    NSWindow *window = note.object;
                    if ([window isKindOfClass:[NSWindow class]]) {
                        applyWindowButtonsLayout(window);
                    }
                }];
                [windowButtonObservers addObject:token];
            }
        }

        for (NSWindow *window in NSApp.windows) {
            applyWindowButtonsLayout(window);
        }
    });
}

void window_buttons_unobserve(void) {
    dispatch_async(dispatch_get_main_queue(), ^{
        windowButtonsEnabled = NO;
        cachedButtonSpacing = 0.0;
        if (windowButtonObservers) {
            NSNotificationCenter *center = [NSNotificationCenter defaultCenter];
            for (id observer in windowButtonObservers) {
                [center removeObserver:observer];
            }
            [windowButtonObservers removeAllObjects];
            windowButtonObservers = nil;
        }
    });
}

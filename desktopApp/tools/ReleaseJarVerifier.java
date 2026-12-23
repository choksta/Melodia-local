import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

// 链接发布版 JAR 中的全部类，拦截 ProGuard 改写后 StackMapTable 不合法等启动即崩的字节码问题
public final class ReleaseJarVerifier {
    private ReleaseJarVerifier() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            System.err.println("未传入待校验的 JAR");
            System.exit(2);
        }
        List<File> jars = new ArrayList<>();
        URL[] urls = new URL[args.length];
        for (int i = 0; i < args.length; i++) {
            File jar = new File(args[i]);
            if (!jar.isFile()) {
                System.err.println("JAR 不存在：" + jar.getAbsolutePath());
                System.exit(2);
            }
            jars.add(jar);
            urls[i] = jar.toURI().toURL();
        }

        List<String> failures = new ArrayList<>();
        int checked = 0;
        // 非引导类加载器加载的类默认都会经过字节码校验
        try (URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            for (File jar : jars) {
                try (ZipFile zip = new ZipFile(jar)) {
                    for (ZipEntry entry : Collections.list(zip.entries())) {
                        String className = toClassName(entry.getName());
                        if (className == null) {
                            continue;
                        }
                        checked++;
                        try {
                            // 反射取方法会强制链接（含校验），但不执行静态初始化
                            Class.forName(className, false, loader).getDeclaredMethods();
                        } catch (VerifyError | ClassFormatError e) {
                            failures.add(jar.getName() + " " + className + "：" + firstLine(e));
                        } catch (LinkageError | ClassNotFoundException | SecurityException ignored) {
                            // 裁剪后残留的未使用类缺少可选依赖，运行期不会加载
                        }
                    }
                }
            }
        }

        if (!failures.isEmpty()) {
            System.err.println("发布版 JAR 字节码校验失败（" + failures.size() + " 个类）：");
            failures.forEach(failure -> System.err.println("  " + failure));
            System.exit(1);
        }
        System.out.println("发布版 JAR 字节码校验通过，共 " + checked + " 个类");
    }

    private static String toClassName(String entryName) {
        if (!entryName.endsWith(".class") ||
            entryName.startsWith("META-INF/") ||
            entryName.endsWith("module-info.class")) {
            return null;
        }
        return entryName.substring(0, entryName.length() - ".class".length()).replace('/', '.');
    }

    private static String firstLine(Throwable error) {
        String message = error.getMessage();
        if (message == null) {
            return error.getClass().getName();
        }
        int newline = message.indexOf('\n');
        return newline < 0 ? message : message.substring(0, newline);
    }
}

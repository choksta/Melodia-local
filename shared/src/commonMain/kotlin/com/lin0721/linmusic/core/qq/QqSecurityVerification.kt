package com.lin0721.linmusic.core.qq

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// 仅允许 https 的 qq.com 及其子域，且不允许携带 userinfo
fun isAllowedQqVerificationUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return false
    val parsed = trimmed.toHttpUrlOrNull() ?: return false
    if (!parsed.scheme.equals("https", ignoreCase = true)) return false
    if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
    val authority = trimmed.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.contains('@')) return false
    val host = parsed.host.lowercase()
    return host == "qq.com" || host.endsWith(".qq.com")
}

// 网页验证桥接脚本：轮询包装 Music.client.open，幂等注入供双端复用
fun buildQqWebVerificationScript(bridgeName: String): String {
    val escapedBridge = bridgeName.replace("\\", "").replace("'", "").replace("\"", "")
    return """
        (function() {
          function report(kind, msg) {
            var bridge = window.$escapedBridge;
            if (!bridge) return;
            if (kind === 'passed' && typeof bridge.onPassed === 'function') {
              bridge.onPassed();
            } else if (kind === 'cancel' && typeof bridge.onCancel === 'function') {
              bridge.onCancel();
            } else if (kind === 'error' && typeof bridge.onError === 'function') {
              bridge.onError(String(msg || '安全验证失败'));
            }
          }
          function tryHook() {
            var client = window.Music && window.Music.client;
            if (!client || typeof client.open !== 'function') return false;
            var origOpen = client.open;
            if (origOpen.__melodiaVerifyWrapped) return true;
            var wrapped = function(mod, method, params) {
              if (mod === 'ui' && method === 'setSecureVerificationStatus') {
                var rawStatus = params && typeof params.status !== 'undefined' ? Number(params.status) : NaN;
                if (rawStatus === 0) {
                  report('passed');
                } else if (rawStatus === 1) {
                  report('cancel');
                } else {
                  report('error', '安全验证未通过');
                }
              }
              return origOpen.apply(this, arguments);
            };
            wrapped.__melodiaVerifyWrapped = true;
            client.open = wrapped;
            return true;
          }
          if (tryHook()) return;
          if (window.__melodiaVerifyPollTimer) return;
          window.__melodiaVerifyPollTimer = window.setInterval(function() {
            if (tryHook()) {
              window.clearInterval(window.__melodiaVerifyPollTimer);
              window.__melodiaVerifyPollTimer = 0;
            }
          }, 100);
        })();
    """.trimIndent()
}

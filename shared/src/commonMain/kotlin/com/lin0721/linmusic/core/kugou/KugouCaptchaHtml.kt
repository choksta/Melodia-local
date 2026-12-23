package com.lin0721.linmusic.core.kugou

const val KUGOU_CAPTCHA_BRIDGE_NAME = "MelodiaCaptcha"
const val KUGOU_CAPTCHA_BASE_URL = "https://kugou.com"

// 两端共用的腾讯滑块页面 HTML；调用方负责在 window.MelodiaCaptcha 上挂载 onSuccess/onCancel/onError
fun buildKugouCaptchaHtml(
    txAppId: String,
    title: String = ""
): String {
    val escapedAppId = escapeJsSingleQuoted(txAppId)
    val escapedTitle = escapeHtml(title)
    return """
        <!DOCTYPE html>
        <html lang="zh-CN">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
          <title>$escapedTitle</title>
          <style>
            html, body {
              margin: 0;
              padding: 0;
              width: 100%;
              height: 100%;
              overflow: hidden;
              background: #ffffff;
            }
          </style>
        </head>
        <body>
          <script>
            function reportError(msg) {
              if (window.$KUGOU_CAPTCHA_BRIDGE_NAME && window.$KUGOU_CAPTCHA_BRIDGE_NAME.onError) {
                window.$KUGOU_CAPTCHA_BRIDGE_NAME.onError(String(msg || '验证码加载失败'));
              }
            }
            function openCaptcha() {
              try {
                if (typeof window.TencentCaptcha === 'undefined') {
                  reportError('腾讯验证码加载失败');
                  return;
                }
                var captcha = new window.TencentCaptcha(
                  '$escapedAppId',
                  function (res) {
                    if (res && Number(res.ret) === 0 && res.ticket && res.randstr) {
                      window.$KUGOU_CAPTCHA_BRIDGE_NAME.onSuccess(String(res.ticket), String(res.randstr));
                    } else {
                      window.$KUGOU_CAPTCHA_BRIDGE_NAME.onCancel();
                    }
                  },
                  { type: '', showHeader: false }
                );
                captcha.show();
              } catch (e) {
                reportError(e && e.message ? e.message : '验证码初始化失败');
              }
            }
          </script>
          <script src="https://turing.captcha.qcloud.com/TCaptcha.js" onload="openCaptcha()" onerror="reportError('腾讯验证码脚本加载失败')"></script>
        </body>
        </html>
    """.trimIndent()
}

private fun escapeJsSingleQuoted(raw: String): String = raw
    .replace("\\", "\\\\")
    .replace("'", "\\'")
    .replace("\"", "\\\"")
    .replace("\n", "")
    .replace("\r", "")

private fun escapeHtml(raw: String): String = raw
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

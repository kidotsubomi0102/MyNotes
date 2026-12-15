package com.yinji.my;

import java.io.EOFException;
import java.net.SocketTimeoutException;
import java.util.Locale;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;

/** UI wording only. Do not put raw exception text in the message or in a toast. */
enum ConnectionNotice {
    HANDSHAKE_CLOSED("加密连接中断", "TLS 握手期间连接已关闭。无法据此判断配对是否失效。"),
    HANDSHAKE_TIMEOUT("加密连接超时", "TLS 握手未及时完成。无法据此判断配对是否失效。"),
    HANDSHAKE_FAILED("加密连接失败", "TLS 握手未完成。无法据此判断配对是否失效。"),
    TLS_ERROR("加密通信失败", "安全连接发生错误，未能完成通信。"),
    TIMEOUT("连接超时", "等待响应超时。"),
    CLOSED("连接已断开", "连接已关闭，未能完成读取。"),
    DENIED("设备拒绝了认证", "设备明确拒绝了本次身份验证。"),
    UNAVAILABLE("未发现无线调试连接", "本次未发现可用的连接，无法判断配对状态。"),
    NO_DATA("没有读到数据", "未取得本次同步所需的数据。"),
    OTHER("本次读取失败", "无法确认失败原因。");

    final String title;
    final String detail;

    ConnectionNotice(String title, String detail) {
        this.title = title;
        this.detail = detail;
    }

    static ConnectionNotice classify(Throwable error, boolean connectionFound) {
        if (error == null) return connectionFound ? NO_DATA : UNAVAILABLE;
        boolean handshake = false, tls = false, timedOut = false, closed = false, denied = false;
        // Limit traversal in case a provider creates a circular cause chain.
        Throwable cause = error;
        for (int i = 0; cause != null && i < 12; i++, cause = cause.getCause()) {
            String text = String.valueOf(cause.getMessage()).toLowerCase(Locale.ROOT);
            handshake |= cause instanceof SSLHandshakeException || text.contains("sslhandshakeexception");
            tls |= cause instanceof SSLException;
            timedOut |= cause instanceof SocketTimeoutException || text.contains("timed out")
                    || text.contains("timeout");
            closed |= cause instanceof EOFException || text.contains("connection closed")
                    || text.contains("connection reset") || text.contains("peer shut down")
                    || text.contains("连接已关闭");
            denied |= text.equals("认证被拒绝") || text.equals("认证被拒绝（密钥未被信任）");
        }
        if (handshake) {
            if (closed) return HANDSHAKE_CLOSED;
            if (timedOut) return HANDSHAKE_TIMEOUT;
            return HANDSHAKE_FAILED;
        }
        if (tls) return TLS_ERROR;
        if (timedOut) return TIMEOUT;
        if (closed) return CLOSED;
        return denied ? DENIED : OTHER;
    }
}

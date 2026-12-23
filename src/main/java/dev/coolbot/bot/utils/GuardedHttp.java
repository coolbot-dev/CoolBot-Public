package dev.coolbot.bot.utils;

import okhttp3.*;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Dedicated client for untrusted destinations. Never use a system proxy or an unchecked redirect. */
public final class GuardedHttp {
    private static final int LIMIT = 1_048_576;
    private static final Set<String> FORBIDDEN = Set.of("host", "connection", "content-length",
            "transfer-encoding", "upgrade", "proxy-authorization", "proxy-connection", "te", "trailer");
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).dns(GuardedHttp::resolve)
            .addNetworkInterceptor(chain -> {
                check(chain.connection().socket().getInetAddress());
                return chain.proceed(chain.request());
            }).build();

    private GuardedHttp() {}

    static void check(InetAddress ip) throws UnknownHostException {
        byte[] raw = ip.getAddress();
        int a = raw[0] & 255, b = raw[1] & 255;
        boolean reserved = raw.length == 4
                ? a == 0 || a >= 224 || (a == 100 && b >= 64 && b <= 127)
                    || (a == 198 && (b == 18 || b == 19)) || (a == 192 && b == 0 && raw[2] == 0)
                : (a & 0xe0) != 0x20 || (a == 0x20 && (b == 2 || (b == 1 && raw[2] == 0 && raw[3] == 0)));
        if (reserved || ip.isAnyLocalAddress() || ip.isLoopbackAddress() || ip.isLinkLocalAddress()
                || ip.isSiteLocalAddress() || ip.isMulticastAddress())
            throw new UnknownHostException("Destination is not public");
    }

    private static List<InetAddress> resolve(String host) throws UnknownHostException {
        var addresses = List.of(InetAddress.getAllByName(host));
        for (var ip : addresses) check(ip);
        return addresses;
    }

    public record Result(int statusCode, String body, Map<String,List<String>> headers, String contentType) {}

    public static Result send(String url, String method, Map<String,String> headers, String body, int seconds)
            throws IOException {
        long deadline = System.nanoTime() + Duration.ofSeconds(Math.clamp(seconds, 1, 30)).toNanos();
        method = method.toUpperCase(Locale.ROOT);
        if (!Set.of("GET","HEAD","DELETE","PATCH","PUT","POST").contains(method))
            throw new IOException("Unsupported HTTP method");
        if (body != null && body.length() > LIMIT) throw new IOException("Request too large");
        RequestBody payload = switch (method) {
            case "POST", "PUT", "PATCH" -> RequestBody.create(body == null ? "" : body, MediaType.get("application/json"));
            default -> null;
        };
        var builder = new Request.Builder().url(url).method(method, payload);
        for (var entry : headers.entrySet()) {
            if (FORBIDDEN.contains(entry.getKey().toLowerCase(Locale.ROOT))) throw new IOException("Reserved header");
            builder.header(entry.getKey(), entry.getValue());
        }
        Request request = builder.build();
        for (int redirects = 0; redirects <= 4; redirects++) {
            var target = request.url();
            if (!target.username().isEmpty() || !target.password().isEmpty()) throw new IOException("URL credentials blocked");
            // Literal addresses may bypass the DNS callback.
            if (target.host().contains(":") || target.host().matches("[0-9.]+"))
                check(InetAddress.getByName(target.host()));
            var call = CLIENT.newCall(request);
            if (deadline - System.nanoTime() <= 0) throw new SocketTimeoutException();
            call.timeout().deadlineNanoTime(deadline);
            try (var response = call.execute()) {
                String location = response.header("Location");
                if (response.isRedirect() && location != null && method.equals("GET")) {
                    var next = target.resolve(location);
                    if (next == null || (target.isHttps() && !next.isHttps())) throw new IOException("Invalid redirect");
                    boolean same = target.host().equals(next.host()) && target.port() == next.port()
                            && target.scheme().equals(next.scheme());
                    request = (same ? request.newBuilder() : new Request.Builder()).url(next).build();
                    continue;
                }
                byte[] bytes = response.body() == null ? new byte[0] : response.body().byteStream().readNBytes(LIMIT + 1);
                if (bytes.length > LIMIT) throw new IOException("Response too large");
                return new Result(response.code(), new String(bytes, StandardCharsets.UTF_8),
                        response.headers().toMultimap(), response.header("Content-Type", ""));
            }
        }
        throw new IOException("Too many redirects");
    }
}

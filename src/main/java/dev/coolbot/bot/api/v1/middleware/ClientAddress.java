package dev.coolbot.bot.api.v1.middleware;

import spark.Request;
import java.net.InetAddress;

final class ClientAddress {
    private ClientAddress() {}

    static String from(Request request) {
        return resolve(request.raw().getRemoteAddr(), request.headers("CF-Connecting-IP"));
    }

    static String resolve(String peer, String forwarded) {
        if (peer == null || forwarded == null || forwarded.length() > 45) return peer;
        try {
            if (!InetAddress.ofLiteral(peer).isLoopbackAddress()) return peer;
            return InetAddress.ofLiteral(forwarded).getHostAddress();
        } catch (IllegalArgumentException invalid) {
            return peer;
        }
    }
}

package dev.coolbot.bot.api;

import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.handler.gzip.GzipHandler;
import org.eclipse.jetty.util.thread.QueuedThreadPool;
import org.eclipse.jetty.util.thread.ThreadPool;
import spark.embeddedserver.jetty.JettyServerFactory;

final class CompressedJettyServerFactory implements JettyServerFactory {

    @Override
    public Server create(int maxThreads, int minThreads, int threadTimeoutMillis) {
        if (maxThreads > 0) {
            int max = maxThreads;
            int min = minThreads > 0 ? minThreads : 8;
            int idleTimeout = threadTimeoutMillis > 0 ? threadTimeoutMillis : 60000;
            return new CompressionAwareJettyServer(new QueuedThreadPool(max, min, idleTimeout));
        }

        return new CompressionAwareJettyServer();
    }

    @Override
    public Server create(ThreadPool threadPool) {
        return threadPool != null
                ? new CompressionAwareJettyServer(threadPool)
                : new CompressionAwareJettyServer();
    }

    private static final class CompressionAwareJettyServer extends Server {
        private CompressionAwareJettyServer() {
            super();
        }

        private CompressionAwareJettyServer(ThreadPool threadPool) {
            super(threadPool);
        }

        @Override
        public void setHandler(Handler handler) {
            if (handler instanceof GzipHandler) {
                super.setHandler(handler);
                return;
            }

            GzipHandler gzipHandler = new GzipHandler();
            gzipHandler.setMinGzipSize(1024);
            gzipHandler.addIncludedMimeTypes(
                    "application/json",
                    "text/plain",
                    "text/html",
                    "text/css",
                    "application/javascript",
                    "text/javascript",
                    "application/xml",
                    "text/xml",
                    "image/svg+xml"
            );
            gzipHandler.addExcludedPaths("/ws/dashboard");
            gzipHandler.setHandler(handler);

            super.setHandler(gzipHandler);
        }
    }
}

package dev.coolbot.bot.utils;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Count expanded bytes, including skipped entries and entries with unknown sizes. */
public final class SafeZip extends ZipInputStream {
    private final long perFile, total;
    private long bytes, current;
    private final Set<String> names = new HashSet<>();

    public SafeZip(InputStream stream, boolean template) {
        super(stream);
        perFile = (template ? 8L : 128L) << 20;
        total = (template ? 32L : 512L) << 20;
    }

    @Override public ZipEntry getNextEntry() throws IOException {
        closeEntry();
        current = 0;
        ZipEntry entry = super.getNextEntry();
        if (entry == null) return null;
        String name = entry.getName();
        if (name.length() > 512 || name.contains("\\") || name.contains(":") || name.startsWith("/")
                || names.size() >= 1024 || !names.add(name.toLowerCase(Locale.ROOT)))
            throw new IOException("Invalid or duplicate archive entry");
        String path = entry.isDirectory() ? name.substring(0, name.length() - 1) : name;
        for (String part : path.split("/", -1)) {
            if (part.isBlank() || part.endsWith(".") || part.endsWith(" ")
                    || part.matches("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\..*)?"))
                throw new IOException("Unsafe archive path");
        }
        if (entry.getSize() > perFile || entry.getSize() > total - bytes)
            throw new IOException("Archive size limit exceeded");
        return entry;
    }

    @Override public int read(byte[] b, int off, int len) throws IOException {
        int n = super.read(b, off, len);
        if (n > 0) {
            current += n;
            bytes += n;
            if (current > perFile || bytes > total) throw new IOException("Archive size limit exceeded");
        }
        return n;
    }

    public void extract(Path destination) throws IOException {
        Path root = Files.createDirectories(destination).toRealPath();
        ZipEntry entry;
        while ((entry = getNextEntry()) != null) {
            Path out = root.resolve(entry.getName()).normalize();
            if (!out.startsWith(root) || out.equals(root)) throw new IOException("Unsafe archive path");
            Path parent = entry.isDirectory() ? out : out.getParent();
            Path cursor = root;
            for (Path part : root.relativize(parent)) {
                cursor = cursor.resolve(part);
                if (!Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(cursor);
                if (!Files.isDirectory(cursor, LinkOption.NOFOLLOW_LINKS) || !cursor.toRealPath().startsWith(root))
                    throw new IOException("Unsafe archive directory");
            }
            if (!entry.isDirectory()) {
                try (var stream = Files.newOutputStream(out, StandardOpenOption.CREATE_NEW)) {
                    transferTo(stream);
                }
            }
        }
    }
}

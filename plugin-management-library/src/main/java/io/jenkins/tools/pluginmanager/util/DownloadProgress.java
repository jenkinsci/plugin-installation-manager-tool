package io.jenkins.tools.pluginmanager.util;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Reports how many plugins of a batch have finished downloading, one complete line per plugin.
 * Downloads run in parallel, so updates are synchronized: lines never interleave and the counters
 * always appear in order, which reads well both in a terminal and in a CI log.
 */
public class DownloadProgress {

    private final int total;
    private final Consumer<String> output;
    private int finished;

    /**
     * @param total number of plugins in the batch
     * @param output receives each progress line
     */
    public DownloadProgress(int total, Consumer<String> output) {
        if (total < 0) {
            throw new IllegalArgumentException("total must not be negative: " + total);
        }
        this.total = total;
        this.output = output;
    }

    public int getTotal() {
        return total;
    }

    public synchronized int getFinished() {
        return finished;
    }

    /**
     * Announces the batch, for example {@code Downloading 3 plugins}.
     */
    public synchronized void started() {
        output.accept(String.format(Locale.ROOT, "Downloading %d plugin%s", total, total == 1 ? "" : "s"));
    }

    /**
     * Records a successful download. Reports a line such as {@code Downloaded git 5.2.1 (1.4 MB) [2/3]}.
     *
     * @param name plugin name
     * @param version plugin version, or {@code null} if unknown
     * @param sizeInBytes size of the downloaded file, or a negative value if unknown
     */
    public synchronized void downloaded(String name, Object version, long sizeInBytes) {
        finished++;
        StringBuilder line = new StringBuilder("Downloaded ").append(describe(name, version));
        if (sizeInBytes >= 0) {
            line.append(" (").append(formatSize(sizeInBytes)).append(')');
        }
        output.accept(line.append(counter()).toString());
    }

    /**
     * Records a failed download. Reports a line such as {@code Failed to download git 5.2.1 [2/3]}.
     *
     * @param name plugin name
     * @param version plugin version, or {@code null} if unknown
     */
    public synchronized void failed(String name, Object version) {
        finished++;
        output.accept("Failed to download " + describe(name, version) + counter());
    }

    private static String describe(String name, Object version) {
        return version == null ? name : name + " " + version;
    }

    private String counter() {
        return " [" + finished + "/" + total + "]";
    }

    /**
     * Formats a byte count with binary units and one decimal place, for example {@code 512 B} or {@code 1.4 MB}.
     *
     * @param bytes number of bytes, not negative
     * @return human-readable size
     */
    public static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        String[] units = {"KB", "MB", "GB", "TB"};
        double value = bytes;
        int unit = -1;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(Locale.ROOT, "%.1f %s", value, units[unit]);
    }
}

package io.jenkins.tools.pluginmanager.util;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DownloadProgressTest {

    private final List<String> lines = new ArrayList<>();

    @Test
    void startedAnnouncesTotal() {
        new DownloadProgress(3, lines::add).started();
        new DownloadProgress(1, lines::add).started();

        assertThat(lines).containsExactly("Downloading 3 plugins", "Downloading 1 plugin");
    }

    @Test
    void countsSuccessesAndFailures() {
        DownloadProgress progress = new DownloadProgress(3, lines::add);

        progress.downloaded("git", "5.2.1", 1468006);
        progress.failed("broken", "1.0");
        progress.downloaded("custom", null, -1);

        assertThat(lines).containsExactly(
                "Downloaded git 5.2.1 (1.4 MB) [1/3]",
                "Failed to download broken 1.0 [2/3]",
                "Downloaded custom [3/3]");
        assertThat(progress.getFinished()).isEqualTo(3);
        assertThat(progress.getTotal()).isEqualTo(3);
    }

    @Test
    void parallelUpdatesKeepCountersInOrder() {
        int total = 500;
        List<String> parallelLines = new ArrayList<>();
        DownloadProgress progress = new DownloadProgress(total, parallelLines::add);

        IntStream.range(0, total).parallel().forEach(i -> progress.downloaded("plugin" + i, "1.0", 10));

        assertThat(progress.getFinished()).isEqualTo(total);
        assertThat(parallelLines).hasSize(total);
        for (int i = 0; i < total; i++) {
            assertThat(parallelLines.get(i)).endsWith(" [" + (i + 1) + "/" + total + "]");
        }
    }

    @Test
    void rejectsNegativeTotal() {
        assertThatThrownBy(() -> new DownloadProgress(-1, lines::add))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void formatSize() {
        assertThat(DownloadProgress.formatSize(0)).isEqualTo("0 B");
        assertThat(DownloadProgress.formatSize(1023)).isEqualTo("1023 B");
        assertThat(DownloadProgress.formatSize(1024)).isEqualTo("1.0 KB");
        assertThat(DownloadProgress.formatSize(1536)).isEqualTo("1.5 KB");
        assertThat(DownloadProgress.formatSize(5L * 1024 * 1024)).isEqualTo("5.0 MB");
        assertThat(DownloadProgress.formatSize(3L * 1024 * 1024 * 1024)).isEqualTo("3.0 GB");
    }
}

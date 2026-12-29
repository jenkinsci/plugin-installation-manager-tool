package io.jenkins.tools.pluginmanager.impl;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.common.ConsoleNotifier;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.http.Fault;
import io.jenkins.tools.pluginmanager.config.Config;
import io.jenkins.tools.pluginmanager.config.Credentials;
import io.jenkins.tools.pluginmanager.config.Settings;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import static com.github.stefanbirkner.systemlambda.SystemLambda.tapSystemErrNormalized;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.proxyAllTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PluginManagerWiremockTest {

    private PluginManager pm;
    private Config cfg;

    private WireMockServer archives;
    private WireMockServer protectedArchives;

    private final boolean record = Boolean.parseBoolean(System.getProperty("pluginmanager.record", "false"));

    @TempDir
    private File folder;

    @BeforeEach
    void proxyToWireMock() {
        archives = new WireMockServer(WireMockConfiguration.options().dynamicPort().notifier(new ConsoleNotifier(true)));
        archives.start();
        protectedArchives = new WireMockServer(WireMockConfiguration.options().dynamicPort().notifier(new ConsoleNotifier(true)));
        protectedArchives.start();
        cfg = Config.builder()
                .withJenkinsWar(Settings.DEFAULT_WAR)
                .withPluginDir(new File(folder, "plugins"))
                .withCredentials(Collections.singletonList(new Credentials("myuser", "mypassword", "localhost", protectedArchives.port())))
                .withCachePath(newFolder(folder, "junit").toPath())
                .build();
        pm = new PluginManager(cfg);

        if (record) {
            archives.stubFor(proxyAllTo("http://archives.jenkins-ci.org").atPriority(1));
        }
        // the mappings from src/test/resources/mappings are used otherwise
    }

    @AfterEach
    void noMoreWireMock() {
        if (record) {
            archives.snapshotRecord();
        }
        archives.stop();
        archives = null;
    }

    @Test
    void downloadToFileTest() {
        Plugin plugin = new Plugin("pluginName", "pluginVersion", "pluginURL", null);
        int wireMockPort = archives.port();
        assertThat(pm.downloadToFile("http://localhost:" + wireMockPort + "/plugins/mailer/1.32/mailer.hpi", plugin, null)).isTrue();
    }

    @Test
    void downloadToFileWithBasicAuthTest() {
        Plugin plugin = new Plugin("pluginName", "pluginVersion", "pluginURL", null);
        int wireMockPort = protectedArchives.port();
        assertThat(pm.downloadToFile("http://localhost:" + wireMockPort + "/protectedplugins/mailer/1.32/mailer.hpi", plugin, null)).isTrue();
    }

    @Test
    void downloadToFileWithBasicAuthAndIncorrectCredentialsTest() {
        Plugin plugin = new Plugin("pluginName", "pluginVersion", "pluginURL", null);
        int wireMockPort = archives.port(); // no credentials configured for this port
        assertThat(pm.downloadToFile("http://localhost:" + wireMockPort + "/protectedplugins/mailer/1.32/mailer.hpi", plugin, null)).isFalse();
    }

    @Test
    void downloadHttpToFileNotFoundNotRetriedTest() {
        Plugin plugin = new Plugin("nonexistent", "1.0", null, null);
        int wireMockPort = archives.port();
        File targetFile = new File(folder, "test.hpi");
        String url = "http://localhost:" + wireMockPort + "/plugins/nonexistent/1.0/nonexistent.hpi";
        assertThat(pm.downloadHttpToFile(url, plugin, targetFile, 3)).isFalse();
        archives.verify(1, getRequestedFor(urlEqualTo("/plugins/nonexistent/1.0/nonexistent.hpi")));
    }

    @Test
    void getJsonWithBasicAuth() throws Exception {
        int wireMockPort = protectedArchives.port();
        assertThat(pm.getJson(new URL("http://localhost:" + wireMockPort + "/update-center.json"), "cache-key")).isNotNull();
    }

    @Test
    void downloadToFileHttpEmptyResponseFaultTest() {
        archives.stubFor(get("/fault/plugin.hpi")
                .willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)));

        Plugin plugin = new Plugin("faultyPlugin", "1.0", null, null);
        int wireMockPort = archives.port();
        String url = "http://localhost:" + wireMockPort + "/fault/plugin.hpi";

        assertThat(pm.downloadToFile(url, plugin, null)).isFalse();
        assertThat(pm.getFailedPlugins()).contains(plugin);
    }

    @Test
    void downloadPluginsThrowsOnHttpFaultTest() {
        archives.stubFor(get("/fault/plugin.hpi")
                .willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)));

        Plugin plugin = new Plugin("faultyPlugin", "1.0", "http://localhost:" + archives.port() + "/fault/plugin.hpi", null);
        assertThatThrownBy(() -> pm.downloadPlugins(Collections.singletonList(plugin)))
                .isInstanceOf(DownloadPluginException.class);
    }

    @Test
    void downloadPluginsSkipFailedPluginsOnHttpFaultTest() {
        archives.stubFor(get("/fault/plugin.hpi")
                .willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)));

        Config skipCfg = Config.builder()
                .withJenkinsWar(Settings.DEFAULT_WAR)
                .withPluginDir(new File(folder, "plugins-skip"))
                .withSkipFailedPlugins(true)
                .withCachePath(newFolder(folder, "junit-skip").toPath())
                .build();
        PluginManager skipPm = new PluginManager(skipCfg);

        Plugin plugin = new Plugin("faultyPlugin", "1.0", "http://localhost:" + archives.port() + "/fault/plugin.hpi", null);
        assertThatCode(() -> skipPm.downloadPlugins(Collections.singletonList(plugin)))
                .doesNotThrowAnyException();
        assertThat(skipPm.getFailedPlugins()).contains(plugin);
    }

    private static final String MIRROR_LIST_HTML = "<html><body>\n"
            + "<h3>Client</h3>\n"
            + "<div>You are connecting with IP address <i>192.0.2.1</i>.<br />\n"
            + "We believe you are near <i>Chicago</i> in <i>United States</i> and have selected mirrors based on this.</div>\n"
            + "<h3>Mirrors</h3>\n"
            + "<table class=\"alt\"><thead><tr><th>Rank</th><th>Mirror Name</th><th>URL</th><th>Country</th>"
            + "<th>Continent</th><th>Distance</th><th>Selection</th></tr></thead>\n"
            + "<tbody>\n"
            + "<tr><td>1.</td><td>ftp-chi.osuosl.org</td>"
            + "<td><a href=\"https://ftp-chi.osuosl.org/pub/jenkins/plugins/mailer/1.32/mailer.hpi\">https://ftp-chi.osuosl.org/pub/jenkins/</a></td>"
            + "<td>US</td><td>NA</td><td>0 Km</td><td>100%</td></tr>\n"
            + "<tr style=\"color: grey;\"><td>2.</td><td>Belnet</td>"
            + "<td><a href=\"https://ftp.belnet.be/mirror/jenkins/plugins/mailer/1.32/mailer.hpi\">https://ftp.belnet.be/mirror/jenkins/</a></td>"
            + "<td>BE</td><td>EU</td><td>6903 Km</td><td>n/a</td></tr>\n"
            + "</tbody></table>\n"
            + "<h3>Excluded Mirrors</h3>\n"
            + "<table class=\"alt\"><tbody>\n"
            + "<tr><td>Excluded<td><a href=\"https://excluded.example.org/jenkins/\">https://excluded.example.org/jenkins/</a></td>"
            + "<td>RO</td><td>EU</td><td>5284 Km</td><td>Country only</td></tr>\n"
            + "</tbody></table>\n"
            + "</body></html>";

    private PluginManager verbosePluginManager(boolean verbose) {
        Config verboseCfg = Config.builder()
                .withJenkinsWar(Settings.DEFAULT_WAR)
                .withPluginDir(new File(folder, "plugins-mirrors"))
                .withJenkinsUcDownloadUrl(toUrl("http://localhost:" + archives.port() + "/plugins"))
                .withIsVerbose(verbose)
                .withCachePath(newFolder(folder, "junit-mirrors").toPath())
                .build();
        return new PluginManager(verboseCfg);
    }

    @Test
    void downloadPluginLogsSuggestedMirrorsInVerboseMode() throws Exception {
        archives.stubFor(get(urlEqualTo("/plugins/mailer/1.32/mailer.hpi?mirrorlist"))
                .willReturn(aResponse().withHeader("Content-Type", "text/html; charset=utf-8").withBody(MIRROR_LIST_HTML)));
        PluginManager verbosePm = verbosePluginManager(true);
        Plugin plugin = new Plugin("mailer", "1.32", null, null);
        File target = new File(folder, "mailer.hpi");

        String stdErr = tapSystemErrNormalized(() -> assertThat(verbosePm.downloadPlugin(plugin, target)).isTrue());

        String mirrorListUrl = "http://localhost:" + archives.port() + "/plugins/mailer/1.32/mailer.hpi?mirrorlist";
        assertThat(stdErr).contains("Suggested mirrors for mailer (from " + mirrorListUrl + "):\n"
                + "  Mirrors selected for a client near Chicago in United States\n"
                + "  1. ftp-chi.osuosl.org https://ftp-chi.osuosl.org/pub/jenkins/plugins/mailer/1.32/mailer.hpi (US, NA, 0 Km, 100%)\n"
                + "  2. Belnet https://ftp.belnet.be/mirror/jenkins/plugins/mailer/1.32/mailer.hpi (BE, EU, 6903 Km, n/a)\n");
        assertThat(stdErr).doesNotContain("excluded.example.org");
        assertThat(target).exists();
    }

    @Test
    void downloadPluginDoesNotRequestMirrorListWithoutVerbose() throws Exception {
        PluginManager quietPm = verbosePluginManager(false);
        Plugin plugin = new Plugin("mailer", "1.32", null, null);

        assertThat(quietPm.downloadPlugin(plugin, new File(folder, "mailer.hpi"))).isTrue();
        archives.verify(0, getRequestedFor(urlEqualTo("/plugins/mailer/1.32/mailer.hpi?mirrorlist")));
    }

    @Test
    void downloadPluginSucceedsWhenMirrorListFails() throws Exception {
        archives.stubFor(get(urlEqualTo("/plugins/mailer/1.32/mailer.hpi?mirrorlist"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        PluginManager verbosePm = verbosePluginManager(true);
        Plugin plugin = new Plugin("mailer", "1.32", null, null);
        File target = new File(folder, "mailer.hpi");

        String stdErr = tapSystemErrNormalized(() -> assertThat(verbosePm.downloadPlugin(plugin, target)).isTrue());

        assertThat(stdErr).contains("Unable to get the mirror list for mailer from http://localhost:" + archives.port()
                + "/plugins/mailer/1.32/mailer.hpi?mirrorlist");
        assertThat(target).exists();
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void downloadPluginSucceedsWhenMirrorListStalls() throws Exception {
        archives.stubFor(get(urlEqualTo("/plugins/mailer/1.32/mailer.hpi?mirrorlist"))
                .willReturn(aResponse().withHeader("Content-Type", "text/html").withBody(MIRROR_LIST_HTML)
                        .withFixedDelay(60_000)));
        PluginManager verbosePm = verbosePluginManager(true);
        Plugin plugin = new Plugin("mailer", "1.32", null, null);
        File target = new File(folder, "mailer.hpi");

        long start = System.nanoTime();
        String stdErr = tapSystemErrNormalized(() -> assertThat(verbosePm.downloadPlugin(plugin, target)).isTrue());
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertThat(stdErr).contains("Unable to get the mirror list for mailer from http://localhost:" + archives.port()
                + "/plugins/mailer/1.32/mailer.hpi?mirrorlist");
        assertThat(stdErr).doesNotContain("Suggested mirrors");
        assertThat(elapsedMillis).isLessThan(PluginManager.MIRROR_LIST_TIMEOUT_MILLIS + 10_000L);
        assertThat(target).exists();
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void logMirrorListStopsAtDeadlineWhenMirrorListTrickles() throws Exception {
        // WireMock buffers its dribbled responses, so use a raw socket that sends one byte every 200 ms:
        // that never trips the socket timeout, but the whole page would take far longer than the deadline
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread trickler = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    BufferedReader request = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                    String line;
                    while ((line = request.readLine()) != null && !line.isEmpty()) {
                        // skip the request headers
                    }
                    OutputStream out = socket.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: 100000\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
                    for (int i = 0; i < 300; i++) {
                        out.write(' ');
                        out.flush();
                        Thread.sleep(200);
                    }
                } catch (IOException | InterruptedException e) {
                    // the client gave up, which is what the test expects
                }
            });
            trickler.setDaemon(true);
            trickler.start();
            PluginManager verbosePm = verbosePluginManager(true);
            String url = "http://localhost:" + server.getLocalPort() + "/plugins/mailer/1.32/mailer.hpi";

            long start = System.nanoTime();
            String stdErr = tapSystemErrNormalized(() -> verbosePm.logMirrorList(url, new Plugin("mailer", "1.32", null, null)));
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            assertThat(stdErr).contains("Unable to get the mirror list for mailer from " + url + "?mirrorlist");
            assertThat(elapsedMillis).isLessThan(PluginManager.MIRROR_LIST_TIMEOUT_MILLIS + 5_000L);
        }
    }

    @Test
    void downloadPluginSkipsMirrorListThatIsNotAnHtmlPage() throws Exception {
        archives.stubFor(get(urlEqualTo("/plugins/mailer/1.32/mailer.hpi?mirrorlist"))
                .willReturn(aResponse().withHeader("Content-Type", "application/java-archive")
                        .withBody(Files.readAllBytes(new File("src/test/resources/junit.hpi").toPath()))));
        PluginManager verbosePm = verbosePluginManager(true);
        Plugin plugin = new Plugin("mailer", "1.32", null, null);
        File target = new File(folder, "mailer.hpi");

        String stdErr = tapSystemErrNormalized(() -> assertThat(verbosePm.downloadPlugin(plugin, target)).isTrue());

        assertThat(stdErr).contains("No mirror list available for mailer");
        assertThat(stdErr).doesNotContain("Suggested mirrors");
        assertThat(target).exists();
    }

    @Test
    void downloadPluginWithCustomUrlDoesNotRequestMirrorList() throws Exception {
        PluginManager verbosePm = verbosePluginManager(true);
        String url = "http://localhost:" + archives.port() + "/plugins/mailer/1.32/mailer.hpi";
        Plugin plugin = new Plugin("mailer", "1.32", url, null);

        assertThat(verbosePm.downloadPlugin(plugin, new File(folder, "mailer.hpi"))).isTrue();
        archives.verify(0, getRequestedFor(urlEqualTo("/plugins/mailer/1.32/mailer.hpi?mirrorlist")));
    }

    private static URL toUrl(String url) {
        try {
            return new URL(url);
        } catch (java.net.MalformedURLException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static File newFolder(File root, String... subDirs) {
        String subFolder = String.join("/", subDirs);
        File result = new File(root, subFolder);
        assertTrue(result.mkdirs(), "Couldn't create folders " + result);
        return result;
    }
}

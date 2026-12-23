package io.jenkins.tools.pluginmanager.parsers;

import io.jenkins.tools.pluginmanager.impl.Plugin;
import io.jenkins.tools.pluginmanager.util.PluginListParser;
import java.util.List;
import org.junit.jupiter.api.Test;

import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;

class TxtOutputConverterTest extends BaseParserTest {

    @Test
    void convert() {
        List<Plugin> originalPlugins = singletonList(plugin("mailer", "1.31"));
        List<Plugin> latestVersionsOfPlugins = pm.getLatestVersionsOfPlugins(originalPlugins);

        String converted = new TxtOutputConverter().convert(latestVersionsOfPlugins);
        assertThat(converted)
                .isEqualTo("mailer:1.32.1");
    }

    @Test
    void convertIncrementals() {
        List<Plugin> originalPlugins = singletonList(plugin("workflow-support", "2.19-rc289.d09828a05a74", "org.jenkins-ci.plugins.workflow"));
        List<Plugin> latestVersionsOfPlugins = pm.getLatestVersionsOfPlugins(originalPlugins);

        String converted = new TxtOutputConverter().convert(latestVersionsOfPlugins);
        assertThat(converted)
                .isEqualTo("workflow-support:incrementals;org.jenkins-ci.plugins.workflow;2.19-rc289.d09828a05a74");
    }

    @Test
    void convertIncrementalsWithUrl() {
        Plugin original = new Plugin("demo", "1.0-rc1", "https://mirror.example/demo.hpi", "org.example");

        String converted = new TxtOutputConverter().convert(singletonList(original));
        assertThat(converted)
                .isEqualTo("demo:incrementals;org.example;1.0-rc1:https://mirror.example/demo.hpi");

        List<Plugin> parsed = new PluginListParser(false).parsePluginTxtLines(singletonList(converted));
        assertThat(parsed).hasSize(1);
        Plugin plugin = parsed.get(0);
        assertThat(plugin.getName()).isEqualTo(original.getName());
        assertThat(plugin.getVersion()).isEqualTo(original.getVersion());
        assertThat(plugin.getGroupId()).isEqualTo(original.getGroupId());
        assertThat(plugin.getUrl()).isEqualTo(original.getUrl());
    }

    @Test
    void convertUrl() {
        List<Plugin> originalPlugins = singletonList(pluginWithUrl("script-security", "http://ftp-chi.osuosl.org/pub/jenkins/plugins/script-security/1.56/script-security.hpi"));
        List<Plugin> latestVersionsOfPlugins = pm.getLatestVersionsOfPlugins(originalPlugins);

        String converted = new TxtOutputConverter().convert(latestVersionsOfPlugins);
        assertThat(converted)
                .isEqualTo("script-security:latest:http://ftp-chi.osuosl.org/pub/jenkins/plugins/script-security/1.56/script-security.hpi");
    }

    @Test
    void convertNoUpdated() {
        List<Plugin> originalPlugins = singletonList(plugin("mailer", "1.32.1"));
        List<Plugin> latestVersionsOfPlugins = pm.getLatestVersionsOfPlugins(originalPlugins);

        String converted = new TxtOutputConverter().convert(latestVersionsOfPlugins);
        assertThat(converted)
                .isEqualTo("mailer:1.32.1");
    }
}

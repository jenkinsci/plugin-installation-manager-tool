package io.jenkins.tools.pluginmanager.util;

import hudson.util.VersionNumber;
import io.jenkins.tools.pluginmanager.config.PluginInputException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BomParserTest {

    @TempDir
    Path directory;

    private Path writeBom(String dependencies) throws IOException {
        return Files.writeString(directory.resolve("bom.xml"),
                "<project><dependencyManagement><dependencies>"
                + dependencies
                + "</dependencies></dependencyManagement></project>");
    }

    @Test
    void parsesManagedVersions() throws IOException {
        Path bom = writeBom(
                "<dependency><artifactId>git</artifactId>"
                + "<version>5.8.0</version></dependency>");

        assertThat(BomParser.parse(bom))
                .containsEntry("git", new VersionNumber("5.8.0"));
    }

    @Test
    void acceptsIdenticalDuplicateVersions() throws IOException {
        String dependency = "<dependency><artifactId>git</artifactId>"
                + "<version>5.8.0</version></dependency>";

        assertThat(BomParser.parse(writeBom(dependency + dependency)))
                .hasSize(1);
    }

    @Test
    void rejectsConflictingVersions() throws IOException {
        Path bom = writeBom(
                "<dependency><artifactId>git</artifactId>"
                + "<version>5.8.0</version></dependency>"
                + "<dependency><artifactId>git</artifactId>"
                + "<version>5.9.0</version></dependency>");

        assertThatThrownBy(() -> BomParser.parse(bom))
                .isInstanceOf(PluginInputException.class)
                .hasMessageContaining("Conflicting BOM versions");
    }

    @Test
    void rejectsUnresolvedImports() throws IOException {
        Path bom = writeBom(
                "<dependency><artifactId>another-bom</artifactId>"
                + "<version>1.0</version><type>pom</type>"
                + "<scope>import</scope></dependency>");

        assertThatThrownBy(() -> BomParser.parse(bom))
                .isInstanceOf(PluginInputException.class)
                .hasMessageContaining("BOM imports must be resolved");
    }

    @Test
    void ignoresClassifiedArtifacts() throws IOException {
        Path bom = writeBom(
                "<dependency><artifactId>git</artifactId>"
                + "<version>5.8.0</version></dependency>"
                + "<dependency><artifactId>git</artifactId>"
                + "<version>5.9.0</version>"
                + "<classifier>tests</classifier></dependency>");

        assertThat(BomParser.parse(bom))
                .hasSize(1)
                .containsEntry("git", new VersionNumber("5.8.0"));
    }

    @Test
    void rejectsExternalEntities() throws IOException {
        Path bom = Files.writeString(directory.resolve("unsafe.xml"),
                "<!DOCTYPE project [<!ENTITY external SYSTEM \"file:///etc/passwd\">]>"
                + "<project>&external;</project>");

        assertThatThrownBy(() -> BomParser.parse(bom))
                .isInstanceOf(PluginInputException.class);
    }
}

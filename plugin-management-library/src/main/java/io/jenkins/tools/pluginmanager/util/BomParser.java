package io.jenkins.tools.pluginmanager.util;

import hudson.util.VersionNumber;
import io.jenkins.tools.pluginmanager.config.PluginInputException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

public final class BomParser {

    private BomParser() {
    }

    public static Map<String, VersionNumber> parse(Path path) {
        Map<String, VersionNumber> versions = new HashMap<>();

        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");

            var document = factory.newDocumentBuilder().parse(path.toFile());
            var xpath = XPathFactory.newInstance().newXPath();

            NodeList dependencies = (NodeList) xpath.evaluate(
                    "/project/dependencyManagement/dependencies/dependency",
                    document, XPathConstants.NODESET);

            for (int i = 0; i < dependencies.getLength(); i++) {
                var dependency = dependencies.item(i);

                String type = xpath.evaluate("type", dependency).trim();
                String scope = xpath.evaluate("scope", dependency).trim();
                String classifier = xpath.evaluate("classifier", dependency).trim();

                if ("pom".equals(type) && "import".equals(scope)) {
                    throw new PluginInputException("BOM imports must be resolved using an effective POM");
                }

                if (!classifier.isEmpty()
                        || (!type.isEmpty() && !"jar".equals(type)
                        && !"hpi".equals(type) && !"jpi".equals(type))) {
                    continue;
                }

                String name = xpath.evaluate("artifactId", dependency).trim();
                String version = xpath.evaluate("version", dependency).trim();

                if (name.isEmpty() || version.isEmpty()
                        || name.contains("${") || version.contains("${")) {
                    throw new PluginInputException("Unresolved BOM dependency: " + name);
                }

                VersionNumber candidate = new VersionNumber(version);
                VersionNumber previous = versions.putIfAbsent(name, candidate);

                if (previous != null && !previous.equals(candidate)) {
                    throw new PluginInputException("Conflicting BOM versions for " + name);
                }
            }
        } catch (IOException | SAXException | ParserConfigurationException | XPathExpressionException e) {
            throw new PluginInputException("Unable to parse BOM: " + path, e);
        }

        if (versions.isEmpty()) {
            throw new PluginInputException("No managed versions found in BOM: " + path);
        }

        return versions;
    }
}

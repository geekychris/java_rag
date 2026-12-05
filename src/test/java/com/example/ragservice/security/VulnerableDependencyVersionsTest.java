package com.example.ragservice.security;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/**
 * JRAG-2: the resolved (runtime/test classpath) Maven dependencies must be at or above
 * the first version that fixes their published advisories.
 */
class VulnerableDependencyVersionsTest {

    private static final String[][] MINIMUMS = {
        // groupId, artifactId, minimum fixed version
        {"org.apache.tika", "tika-core", "3.2.2"},
        {"org.apache.tomcat.embed", "tomcat-embed-core", "10.1.58"},
        {"org.apache.tomcat.embed", "tomcat-embed-websocket", "10.1.19"},
        {"org.springframework", "spring-web", "6.1.21"},
        {"org.springframework", "spring-webmvc", "6.1.14"},
        {"org.springframework", "spring-context", "6.1.20"},
        {"org.bouncycastle", "bcprov-jdk18on", "1.85"},
        {"com.fasterxml.jackson.core", "jackson-databind", "2.18.11"},
        {"com.fasterxml.jackson.core", "jackson-core", "2.18.11"},
        {"ch.qos.logback", "logback-core", "1.5.34"},
        {"org.apache.logging.log4j", "log4j-api", "2.25.5"},
        {"org.apache.commons", "commons-lang3", "3.18.0"},
        {"org.apache.commons", "commons-compress", "1.26.0"},
        {"org.apache.poi", "poi-ooxml", "5.4.0"},
        {"org.apache.httpcomponents.client5", "httpclient5", "5.6.3"},
        {"org.apache.httpcomponents.core5", "httpcore5", "5.4.3"},
        {"com.google.protobuf", "protobuf-java", "3.25.5"},
        {"net.minidev", "json-smart", "2.5.2"},
        {"org.opensearch", "opensearch-common", "2.19.4"},
    };

    @Test
    void resolvedDependenciesAreAtOrAboveFixedVersions() throws Exception {
        List<String> vulnerable = new ArrayList<>();
        for (String[] m : MINIMUMS) {
            String path = "META-INF/maven/" + m[0] + "/" + m[1] + "/pom.properties";
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
                if (in == null) {
                    continue; // not on the classpath: nothing to be vulnerable
                }
                Properties p = new Properties();
                p.load(in);
                String actual = p.getProperty("version");
                if (compare(actual, m[2]) < 0) {
                    vulnerable.add(m[0] + ":" + m[1] + " " + actual + " < " + m[2]);
                }
            }
        }
        assertTrue(vulnerable.isEmpty(), "Vulnerable dependency versions resolved: " + vulnerable);
    }

    private static int compare(String a, String b) {
        String[] x = a.split("[.\\-]");
        String[] y = b.split("[.\\-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int xi = i < x.length ? num(x[i]) : 0;
            int yi = i < y.length ? num(y[i]) : 0;
            if (xi != yi) {
                return Integer.compare(xi, yi);
            }
        }
        return 0;
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}

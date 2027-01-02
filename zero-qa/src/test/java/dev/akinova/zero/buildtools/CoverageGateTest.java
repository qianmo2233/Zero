package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Enforces one project-wide line-coverage threshold and a floor for every library module.
 *
 * <p>The gate reads the merged {@code jaCoCo report-aggregate} output produced by {@code zero-qa}
 * before its tests run. Merging the execution data of all eight library modules attributes coverage
 * to the module that owns the class, so the integration tests in {@code zero-paper-platform} now
 * count towards {@code zero-bootstrap} instead of being invisible to it. Module-local reports are
 * deliberately not gated: they under-report cross-module coverage.
 *
 * <p>Standalone runs that must not evaluate coverage (for example refreshing the API index on a
 * clean tree) can pass {@code -Dzero.coverage.skip=true}.
 */
class CoverageGateTest {

    private static final double MIN_AGGREGATE_LINE_COVERAGE = 0.70;

    /**
     * Per-module floors, measured from the merged report. They leave headroom for refactors while
     * still catching a large uncovered module that the aggregate threshold would hide.
     *
     * <p>Reference measurement before the 0.10.0 audit close (merged report): kernel 90.0%, api
     * 89.4%, data 74.4%, bukkit 81.3%, bootstrap 37.7%, paper-platform 67.6%. Before the merge
     * bootstrap was reported at 4.9% and paper-platform at 45.5% because the integration tests were
     * attributed to the wrong modules. The floors are intentionally below those measured values so
     * a refactor has headroom, while the module-local bootstrap artifact (under 5%) can no longer
     * hide behind the aggregate ratio.
     */
    private static final Map<String, Double> MODULE_LINE_FLOORS =
            Map.of(
                    "zero-kernel", 0.75,
                    "zero-api", 0.75,
                    "zero-data", 0.55,
                    "zero-database", 0.55,
                    "zero-ultraft", 0.65,
                    "zero-particle", 0.65,
                    "zero-bukkit", 0.65,
                    "zero-bootstrap", 0.30,
                    "zero-paper-platform", 0.50);

    @Test
    void mergedLineCoverageMeetsAggregateAndPerModuleFloors()
            throws IOException, ParserConfigurationException, SAXException {
        Assumptions.assumeFalse(
                Boolean.getBoolean("zero.coverage.skip"),
                "coverage gate skipped with -Dzero.coverage.skip=true");

        Path report =
                RepoLayout.moduleDir("zero-qa").resolve("target/site/jacoco-aggregate/jacoco.xml");
        assertThat(report)
                .as(
                        "merged JaCoCo report (run the full reactor verify so every module"
                                + " produces execution data before zero-qa)")
                .isRegularFile();

        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        Document document = factory.newDocumentBuilder().parse(report.toFile());
        Element root = document.getDocumentElement();

        LineCounter overall = lineCounter(root, "aggregate");
        assertThat(overall.total()).as("aggregate LINE instructions").isPositive();
        double aggregateRatio = overall.ratio();
        assertThat(aggregateRatio)
                .as(
                        "aggregate line coverage %.4f (%d/%d)",
                        aggregateRatio, overall.covered(), overall.total())
                .isGreaterThanOrEqualTo(MIN_AGGREGATE_LINE_COVERAGE);

        Map<String, LineCounter> modules = new LinkedHashMap<>();
        NodeList children = root.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node node = children.item(index);
            if (node.getNodeType() == Node.ELEMENT_NODE && node.getNodeName().equals("group")) {
                Element group = (Element) node;
                modules.put(
                        group.getAttribute("name"), lineCounter(group, group.getAttribute("name")));
            }
        }
        assertThat(modules.keySet())
                .as("merged report groups for the eight library modules")
                .containsExactlyInAnyOrderElementsOf(MODULE_LINE_FLOORS.keySet());

        long mergedCovered = 0;
        long mergedMissed = 0;
        for (Map.Entry<String, Double> floor : MODULE_LINE_FLOORS.entrySet()) {
            LineCounter counter = modules.get(floor.getKey());
            mergedCovered += counter.covered();
            mergedMissed += counter.missed();
            assertThat(counter.total()).as("%s LINE instructions", floor.getKey()).isPositive();
            assertThat(counter.ratio())
                    .as(
                            "%s line coverage %.4f (%d/%d) must meet the %.2f floor",
                            floor.getKey(),
                            counter.ratio(),
                            counter.covered(),
                            counter.total(),
                            floor.getValue())
                    .isGreaterThanOrEqualTo(floor.getValue());
        }
        assertThat(mergedCovered + mergedMissed)
                .as("module groups account for every aggregate line")
                .isEqualTo(overall.total());
        assertThat(mergedCovered).isEqualTo(overall.covered());
        assertThat(mergedMissed).isEqualTo(overall.missed());
    }

    private static LineCounter lineCounter(Element report, String label) {
        NodeList children = report.getChildNodes();
        for (int index = 0; index < children.getLength(); index++) {
            Node node = children.item(index);
            if (node.getNodeType() == Node.ELEMENT_NODE && node.getNodeName().equals("counter")) {
                Element element = (Element) node;
                if ("LINE".equals(element.getAttribute("type"))) {
                    long covered = Long.parseLong(element.getAttribute("covered"));
                    long missed = Long.parseLong(element.getAttribute("missed"));
                    return new LineCounter(covered, missed);
                }
            }
        }
        throw new AssertionError("No LINE counter for " + label + " in " + report.getNodeName());
    }

    private record LineCounter(long covered, long missed) {

        long total() {
            return covered + missed;
        }

        double ratio() {
            return total() == 0 ? 0.0 : (double) covered / total();
        }
    }
}

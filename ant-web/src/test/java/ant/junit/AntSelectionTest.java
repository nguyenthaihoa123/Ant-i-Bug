package ant.junit;

import org.junit.jupiter.api.Test;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import static org.junit.jupiter.api.Assertions.*;

class AntSelectionTest {
    @Test void rejectsUnknownIncludesEvenWhenEmptyIsAllowed() {
        var properties = new Properties();
        properties.setProperty("ant.suite", "OrdersTest,TypoTest,wrong.OrdersTest");
        properties.setProperty("ant.allowEmpty", "true");
        var filter = AntSelection.parse(properties);
        var error = assertThrows(IllegalArgumentException.class, () -> filter.select(List.of("demo.OrdersTest")));
        assertEquals("Unknown ant.suite: TypoTest, wrong.OrdersTest", error.getMessage());
    }

    @Test void validatesBeforeExclusionsAndSharding() {
        var properties = new Properties();
        properties.setProperty("ant.suite", "ATest,demo.BTest,CTest");
        properties.setProperty("ant.excludeSuite", "CTest");
        var classes = List.of("demo.ATest", "demo.BTest", "demo.CTest");
        var selected = new HashSet<String>();
        for (int shard = 1; shard <= 2; shard++) {
            properties.setProperty("ant.shard", shard + "/2");
            var result = AntSelection.parse(properties).select(classes);
            assertEquals(1, result.size());
            assertTrue(selected.add(result.getFirst()));
        }
        assertEquals(java.util.Set.of("demo.ATest", "demo.BTest"), selected);
        properties.setProperty("ant.suite", "CTest");
        properties.setProperty("ant.allowEmpty", "true");
        assertTrue(AntSelection.parse(properties).select(classes).isEmpty());
    }

    @Test void partitionsClassesExactlyOnce() {
        var selected = new HashSet<String>();
        var properties = new Properties();
        for (int shard = 1; shard <= 5; shard++) {
            properties.setProperty("ant.shard", shard + "/5");
            var filter = AntSelection.parse(properties);
            for (int i = 0; i < 100; i++) {
                String name = "demo.C" + i + "Test";
                assertEquals(filter.includes(name), AntSelection.parse(properties).includes(name));
                if (filter.includes(name)) assertTrue(selected.add(name));
            }
        }
        assertEquals(100, selected.size());
    }

    @Test void excludesAndValidates() {
        var properties = new Properties();
        properties.setProperty("ant.suite", "AlphaTest,demo.BetaTest");
        properties.setProperty("ant.excludeSuite", "BetaTest");
        var filter = AntSelection.parse(properties);
        assertTrue(filter.includes("demo.AlphaTest"));
        assertFalse(filter.includes("demo.BetaTest"));
        assertFalse(filter.includes("demo.OtherTest"));
        for (String key : List.of("ant.shard", "ant.suite", "ant.tags", "ant.excludeTags", "ant.excludeSuite",
                "ant.rerun", "ant.allowEmpty")) {
            for (String bad : List.of("", "0/1", "2/1", "x,,y")) {
                var invalid = new Properties();
                invalid.setProperty(key, bad);
                assertThrows(IllegalArgumentException.class, () -> AntSelection.parse(invalid));
            }
        }
    }
}

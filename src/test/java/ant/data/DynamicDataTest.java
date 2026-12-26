package ant.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.junit.jupiter.api.Assertions.*;

class DynamicDataTest {
    @Test @ExtendWith(AntDataExtension.class) @AntData("data/dynamic.json")
    void resolvesFieldsOnce() {
        String email = AntMapData.mapData("#account.email");
        assertEquals(email, AntMapData.mapData("#account.email"));
        assertTrue(email.endsWith("@example.test"));
        assertTrue(AntMapData.mapData("#account.phone").matches("09[0-9]{8}"));
        assertTrue(AntMapData.mapData("#code").matches("ORDER-[0-9]{8}-[0-9]{6}"));
        assertNotEquals(AntDynamicData.resolve("${uuid}"), AntMapData.mapData("#id"));
        assertThrows(IllegalArgumentException.class, () -> AntDynamicData.resolve("${missing}"));
    }

    @Test
    void invalidPlaceholdersDoNotEchoData() {
        String canary = "S05_SYNTHETIC_VALUE";
        for (String placeholder : java.util.List.of("${" + canary + "}",
                "${randomDigits:" + canary + "}", "${today:'" + canary + "}")) {
            var failure = assertThrows(IllegalArgumentException.class, () -> AntDynamicData.resolve(placeholder));
            assertFalse(failure.getMessage().contains(canary));
            assertNull(failure.getCause());
        }
    }
}

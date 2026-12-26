package ant.mobile;

import ant.data.*;
import ant.assertions.AntAssert;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static ant.data.AntMapData.mapData;

// Opt in with -Dtest=NativeSmoke and the explicit device flag.
@org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="ant.mobile.deviceSmoke", matches="true")
class NativeSmoke {
    static class Home {
        @Native(android="id=panel", ios="accessibility id=panel") Form form;
        void submit(String name) { form.name.type(name); form.save.tap(); }
    }

    static class Form {
        @Native(android={"id=old", "xpath=.//android.widget.EditText"},
                ios={"accessibility id=old", "xpath=.//XCUIElementTypeTextField"})
        NativeElement name;

        @Native(android={"xpath=.//old", "xpath=.//*[@content-desc='save']", "id=backup"},
                ios={"xpath=.//old", "xpath=.//*[@name='save']", "accessibility id=backup"})
        NativeElement save;

        @Native(android="id=result", ios="accessibility id=result") NativeElement result;
    }

    @Test @ExtendWith(AntDataExtension.class) @AntData("native.json")
    void submit() throws Throwable {
        AntMobile.run(getClass(), mobile -> {
            var home = mobile.page(Home.class);
            mobile.step("submit", () -> home.submit(mapData("#name")));
            AntAssert.verifyEquals("Saved", home.form.result.text());
        });
    }
}

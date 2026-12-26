package ant.web;

import ant.assertions.AntAssert;
import ant.core.AntCore;
import ant.data.AntData;
import ant.event.AntEvent;
import ant.test.AntWebTest;
import ant.wait.AntWait;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ElementTableTest extends AntWebTest {
    @Test
    @AntData("data/public-page.json")
    void readsAndActsOnLiveTable() {
        var events = new ArrayList<AntEvent>();
        AntCore.events().subscribe(events::add);
        AntPage page = web().context().page();
        page.playwrightPage().setContent("""
                <table id="users">
                  <thead><tr><th onclick="const b=this.closest('table').tBodies[0]; b.append(b.rows[0])">Name</th>
                    <th>Action</th></tr></thead>
                  <tbody>
                    <tr><td>O'Neil "A"</td><td><button onclick="this.textContent='Done'">Edit</button></td></tr>
                    <tr><td>Bob</td><td>View</td></tr>
                  </tbody>
                  <tfoot><tr><td><button id="next" onclick="this.closest('table').tBodies[0].innerHTML=''">Next</button></td></tr></tfoot>
                </table>
                """);
        var table = page.element("Users", AntBy.css("#users"));
        assertTrue(AntWait.toBeVisible(table));
        assertEquals(2, table.getRowCount());
        assertEquals(2, table.getColumnCount());
        assertEquals("Bob", table.getCellText(2, "Name"));
        assertEquals(List.of("Edit", "View"), table.getColumnValues("Action"));
        var edit = table.findRow("Name", "O'Neil \"A\"").getCell("Action").findChild("button");
        AntAssert.verifyText(edit, "Edit");
        table.sortBy("Name");
        assertEquals("Bob", table.getCellText(1, "Name"));
        edit.clickElement();
        AntAssert.verifyText(table.getCell(2, "Action"), "Done");
        assertThrows(IllegalArgumentException.class, () -> table.getRow(0));
        assertThrows(IllegalArgumentException.class, () -> table.getColumnValues("missing"));
        table.nextPage("#next");
        assertEquals(0, table.getRowCount());
        assertTrue(events.stream().anyMatch(e -> e.kind() == AntEvent.Kind.WAIT));
        assertFalse(events.toString().contains("O'Neil"));
    }
}

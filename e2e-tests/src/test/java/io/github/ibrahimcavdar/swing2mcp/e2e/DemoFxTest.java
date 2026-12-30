package io.github.ibrahimcavdar.swing2mcp.e2e;

import static io.github.ibrahimcavdar.swing2mcp.e2e.McpSession.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ibrahimcavdar.swing2mcp.e2e.McpSession.Result;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * The basic steps of {@link DemoAppTest} with the JavaFX demo application, and with the same answers. The
 * steps build on each other, so they run in order.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DemoFxTest {

    private McpSession mcp;
    private long pid = -1;

    @BeforeAll
    void startServer() throws Exception {
        TestEnvironment.requireDisplay();
        TestEnvironment.requireJavaFx();
        mcp = TestEnvironment.startServer("demo-fx");
    }

    @AfterAll
    void stopEverything() throws Exception {
        TestEnvironment.kill(pid);
        if (mcp != null) {
            mcp.close();
        }
    }

    @Test
    @Order(1)
    void launchesTheApplicationAndShowsTheLoginDialog() throws Exception {
        Result launched = ok(mcp.call("launch_app", "command", TestEnvironment.fxDemoCommand(),
                "cwd", TestEnvironment.fxDemoDir().toString()));
        pid = TestEnvironment.pidIn(launched.text(), "Launched pid (\\d+)");

        Result login = ok(mcp.call("wait_for", "text", "Log In", "timeoutMs", 30000));
        assertContains(login, "dialog \"Login\"");
        assertContains(login, "textfield \"User name\"");
        assertContains(login, "field=txtUser");
        assertContains(login, "passwordfield \"Password\"");
    }

    @Test
    @Order(2)
    void logsInWithTypedKeys() throws Exception {
        ok(mcp.call("type_text", "ref", "field=txtUser", "text", "admin"));
        Result typed = ok(mcp.call("type_text", "ref", "field=txtPassword", "text", "admin"));
        assertContains(typed, "value=(5 chars, hidden)");

        Result main = ok(mcp.call("click", "ref", "field=btnLogin"));
        assertContains(main, "frame \"ACME Customer Manager 3.2 - admin\"");
        assertContains(main, "row 0: 1 | Ayşe Yılmaz | ayse@example.com | Ankara | [x]");
    }

    @Test
    @Order(3)
    void addsACustomerAndFindsItInTheTable() throws Exception {
        ok(mcp.call("type_text", "ref", "field=txtName", "text", "Ali Veli"));
        // Letters do not get through the key filter of this field.
        assertContains(ok(mcp.call("type_text", "ref", "field=txtPhone", "text", "05a55")), "value=\"0555\"");
        Result selected = ok(mcp.call("select_option", "ref", "field=cmbCity", "value", "İzmir"));
        assertContains(selected, "value=\"İzmir\"");

        Result saved = ok(mcp.call("click", "ref", "field=btnSave"));
        assertContains(saved, "label \"Customer saved: Ali Veli\"");
        assertContains(saved, "rows=4 cols=5");
        Result found = ok(mcp.call("read_items", "ref", "field=tblCustomers", "find", "Ali Veli"));
        assertContains(found, "row 3: 4 | Ali Veli |  | İzmir | [x]");
    }

    @Test
    @Order(4)
    void answersTheDialogAnActionOpens() throws Exception {
        Result answered = ok(mcp.call("click", "ref", "field=btnSave", "dialog", "ok"));
        assertContains(answered, "Answered dialog \"Validation Error\"");
        assertContains(answered, "Full Name must not be empty.");
    }

    @Test
    @Order(5)
    void reportsAnActionThatCannotBeDone() throws Exception {
        Result refused = mcp.call("click", "ref", "field=btnDelete", "timeoutMs", 500);
        assertTrue(refused.error(), "clicking a disabled button must be an error:\n" + refused.text());
        assertContains(refused, "Button \"Delete\" is disabled");
    }

    @Test
    @Order(6)
    void usesTheMenuBar() throws Exception {
        Result menu = mcp.call("select_menu", "path", "Reports > Export to Excel");
        assertTrue(menu.error(), menu.text()); // enabled only while the invoices are shown
        assertContains(ok(mcp.call("select_menu", "path", "Reports > Monthly Sales Report")), "\"Reports\"(selected)");
    }

    /** The children of this node are loaded when it is expanded. */
    @Test
    @Order(7)
    void expandsATreeNodeThatLoadsItsChildren() throws Exception {
        ok(mcp.call("select_option", "ref", "tabs", "value", "Orders"));
        Result expanded = ok(mcp.call("expand_node", "ref", "field=treeCategories", "path", "Archive"));
        assertContains(expanded, "It has 5 children."); // not only the "Loading..." of the first moment
        assertContains(expanded, "2019");
        Result selected = ok(mcp.call("select_option", "ref", "field=treeCategories", "value", "Archive/2021/Q1"));
        assertContains(selected, "selected=\"Categories/Archive/2021/Q1\"");
    }

    /** Drag and drop between two lists, without the drag and drop of the operating system. */
    @Test
    @Order(8)
    void dragsAnItemFromOneListToTheOther() throws Exception {
        ok(mcp.call("select_option", "ref", "tabs", "value", "Planner"));
        Result dragged = ok(mcp.call("drag", "ref", "field=lstBacklog", "value", "Write tests", "toRef", "field=lstWeek"));
        assertContains(dragged, "Dragged \"Write tests\"");
        assertContains(dragged, "label \"Moved 1 task to This week\"");
        assertContains(ok(mcp.call("read_items", "ref", "field=lstWeek")), "Write tests");
        assertFalse(ok(mcp.call("read_items", "ref", "field=lstBacklog")).text().contains("Write tests"));
    }

    @Test
    @Order(9)
    void opensAContextMenuWithTheKeyboard() throws Exception {
        ok(mcp.call("select_option", "ref", "tabs", "value", "Customers"));
        ok(mcp.call("select_option", "ref", "field=tblCustomers", "index", 0));
        assertContains(ok(mcp.call("press_key", "ref", "field=tblCustomers", "key", "Shift+F10")),
                "menuitem \"Load into Form\"");
        assertContains(ok(mcp.call("click", "ref", "menuitem \"Load into Form\"")), "value=\"Ayşe Yılmaz\"");
    }

    /** What does not fit into a toolbar is behind its arrow button. */
    @Test
    @Order(10)
    void clicksAButtonThatDoesNotFitIntoItsToolbar() throws Exception {
        ok(mcp.call("select_option", "ref", "tabs", "value", "FX Lab"));
        ok(mcp.call("select_option", "ref", "tabs #2", "value", "Overflow"));
        ok(mcp.call("click", "ref", "button \"More\""));
        assertContains(ok(mcp.call("click", "ref", "button \"Tool 12\"")), "Tool 12 used");
    }

    /** Icon fonts, switches, code editors and password fields of libraries are none of JavaFX's own controls. */
    @Test
    @Order(11)
    void usesControlsThatOnlyLookLikeThoseOfJavaFx() throws Exception {
        ok(mcp.call("select_option", "ref", "tabs #1", "value", "FX Lab"));
        ok(mcp.call("select_option", "ref", "tabs #2", "value", "Lookalikes"));
        assertContains(ok(mcp.call("click", "ref", "button \"Archive\"")), "\"Archived\"");
        assertContains(ok(mcp.call("click", "ref", "checkbox \"Dark mode\"")), "\"Dark mode on\"");
        Result typed = ok(mcp.call("type_text", "ref", "field=txtCode", "text", "if (x) {\n}"));
        assertContains(typed, "value=\"if (x) {\\n}\"");
        Result secret = ok(mcp.call("type_text", "ref", "passwordfield \"Pin\"", "text", "s3cret"));
        assertContains(secret, "(6 chars, hidden)");
        assertFalse(secret.text().contains("s3cret"), secret.text());
    }

    @Test
    @Order(12)
    void takesAScreenshotAndStopsTheApplication() throws Exception {
        Result shot = ok(mcp.call("screenshot"));
        assertEquals(1, shot.images().size());
        assertTrue(shot.images().get(0).length > 5000, "a 900x660 window does not fit into "
                + shot.images().get(0).length + " bytes");
        assertContains(ok(mcp.call("stop_app", "pid", pid)), "Stopped pid " + pid);
        assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
    }

    private static void assertContains(Result result, String expected) {
        assertTrue(result.text().contains(expected), "Expected '" + expected + "' in:\n" + result.text());
    }
}

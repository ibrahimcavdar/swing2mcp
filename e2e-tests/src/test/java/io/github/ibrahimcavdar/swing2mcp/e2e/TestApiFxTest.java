package io.github.ibrahimcavdar.swing2mcp.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ibrahimcavdar.swing2mcp.test.SwingApp;
import io.github.ibrahimcavdar.swing2mcp.test.Table;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;

import java.util.regex.Pattern;

/**
 * The JavaFX demo application tested through the test API, with the calls a test of a Swing application uses.
 * The steps build on each other, so they run in order.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TestApiFxTest {

    private SwingApp app;

    @BeforeAll
    void startApplication() throws Exception {
        TestEnvironment.requireDisplay();
        TestEnvironment.requireJavaFx();
        app = SwingApp.launchCommand(TestEnvironment.fxDemoCommand(), TestEnvironment.fxDemoDir().toFile());
    }

    @AfterAll
    void stopApplication() {
        if (app != null) {
            app.close();
            assertFalse(ProcessHandle.of(app.pid()).map(ProcessHandle::isAlive).orElse(false));
        }
    }

    @Test
    @Order(1)
    void logsIn() {
        app.timeout(30000).textField("User name").fill("admin");
        app.timeout(5000);
        app.passwordField("Password").fill("admin");
        app.button("Log In").click();
        app.frame("ACME Customer Manager 3.2 - admin").shouldExist();
        app.table().shouldContain("Ayşe Yılmaz | ayse@example.com | Ankara");
    }

    @Test
    @Order(2)
    void addsACustomer() {
        app.textField("Full Name").fill("Ali Veli");
        app.comboBox("City").select("İzmir");
        app.comboBox("City").shouldHaveValue("İzmir");
        app.checkBox("Active customer").shouldBeChecked();
        app.button("Save").click();

        app.label(Pattern.compile("saved: Ali")).shouldExist();
        app.table().shouldHaveRowCount(4);
        app.table().shouldHaveCell(3, "City", "İzmir");
        app.textField("Full Name").shouldHaveValue("");
    }

    @Test
    @Order(3)
    void findsByFieldAndInsideAContainer() {
        app.field("txtEmail").fill("ali@example.com");
        app.group("Customer Details").textField("Email").shouldHaveValue("ali@example.com");
        Table customers = app.field("tblCustomers").asTable();
        customers.selectRow("Mehmet Demir");
        customers.shouldHaveSelectedRow(1);
        app.button("Save").shouldBeEnabled();
    }

    @Test
    @Order(4)
    void usesTabsTreesListsAndSpinners() {
        app.tabs().select("Orders");
        app.tree().select("Office/Stationery");
        assertEquals("Categories/Office/Stationery", app.tree().selectedPath());
        app.field("lstOrders").asList().select("SP-1002 Mehmet Demir");
        app.field("lstOrders").asList().shouldHaveSelectedIndex(1);
        app.spinner("Quantity").fillAndSubmit("7");
        app.spinner("Quantity").shouldHaveValue("7");
        app.tabs().select("Customers");
    }

    @Test
    @Order(5)
    void failsWithWhatIsOnScreenInstead() {
        app.timeout(300);
        AssertionError missing = assertThrows(AssertionError.class, () -> app.button("Sav").click());
        assertTrue(missing.getMessage().contains("Nothing on screen matches button \"Sav\""), missing.getMessage());
        assertTrue(missing.getMessage().contains("\"Save\", \"Clear\""), missing.getMessage());
        AssertionError wrong = assertThrows(AssertionError.class,
                () -> app.comboBox("City").shouldHaveValue("Bursa"));
        assertTrue(wrong.getMessage().contains("should have the value \"Bursa\""), wrong.getMessage());
        app.timeout(5000);

        byte[] png = app.screenshot();
        assertEquals("\u0089PNG", new String(png, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1));
    }

    @Test
    @Order(6)
    void answersADialog() {
        app.button("Clear").click();
        String said = app.button("Save").clickAndAnswer("ok");
        assertTrue(said.contains("Full Name must not be empty."), said);
        app.dialog("Validation Error").shouldNotExist();
    }
}

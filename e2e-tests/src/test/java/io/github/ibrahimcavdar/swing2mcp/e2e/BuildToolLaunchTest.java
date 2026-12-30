package io.github.ibrahimcavdar.swing2mcp.e2e;

import static io.github.ibrahimcavdar.swing2mcp.e2e.McpSession.ok;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ibrahimcavdar.swing2mcp.e2e.McpSession.Result;
import org.codehaus.plexus.classworlds.launcher.Launcher;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

/** Launching an application with a command of a build tool, such as {@code mvn exec:exec}. */
class BuildToolLaunchTest {

    @Test
    void connectsToTheApplicationAndNotToTheBuildTool() throws Exception {
        TestEnvironment.requireDisplay();
        Path classes = Path.of(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        String buildTool = "\"" + Path.of(System.getProperty("java.home"), "bin", "java") + "\" -cp \"" + classes + "\" "
                + Launcher.class.getName() + " " + TestEnvironment.demoCommand();
        long pid = 0;
        try (McpSession mcp = TestEnvironment.startServer("build-tool")) {
            Result launched = ok(mcp.call("launch_app", "command", buildTool,
                    "cwd", TestEnvironment.demoDir().toString()));
            pid = TestEnvironment.pidIn(launched.text(), "Launched pid (\\d+)");
            Result login = ok(mcp.call("wait_for", "text", "Log In", "timeoutMs", 30000));
            assertTrue(login.text().contains("dialog \"Login\""), login.text());
        } finally {
            TestEnvironment.kill(pid);
        }
    }
}

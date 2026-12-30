# Changelog

Notable changes to swing2mcp. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/);
versions follow [Semantic Versioning](https://semver.org/). While the version is 0.x, anything may change
between releases.

## Unreleased

### Fixed

- `launch_app` connects to the application, and no longer to Maven or Gradle, when one of them starts it.
- `spring_beans` finds the Spring context every time on Java 9 and newer.

## 0.2.0 - 2026-12-03

### Added

- Tool annotations: the tools that only read (`snapshot`, `screenshot`, `read_items`, `list_apps`,
  `spring_beans`, `wait_for`) are marked read-only and `stop_app` is marked destructive, for clients that
  use these hints to decide when to ask.
- Locators: the tools take a component by its role and name, such as `button "Save"`, as well as by its
  ref. Unlike a ref, a locator is the same every time the application runs. See
  [docs/testing.md](docs/testing.md).
- Experimental test library, `swing2mcp-test`: tests written in Java use the application through the
  agent, without MCP or a coding agent, for example
  `app.textField("Quantity").fill("3"); app.button("Add").click();`. Its jar contains no MCP code.
  The API may still change. See [docs/testing.md](docs/testing.md).
- The snapshot shows the editor of a table cell while the cell is being edited (`editing row 0 col 1
  "Owner":` with the text field or combo box below it), so it can be typed into or picked from by ref.
  The same for a tree node that is renamed in place (`editing node 3 "Root/Child":`).
- `hover` moves the mouse over a component, or a point or item of it, without pressing a button, for
  rollovers and anything else an application does when the mouse is over it. With `wheel` it also turns
  the mouse wheel there, to scroll or to zoom.
- The snapshot says when the file dialog of the operating system (`java.awt.FileDialog`) is open. It is
  not Swing, so nothing inside it can be seen or used; actions on the other windows are
  refused while it is open, as a user could not reach them either, and `handle_dialog` with
  `button=cancel` closes it without a file.
- `swing2mcp:setup` can also give the chosen coding agents a skill, `swing-ui-test`, that tells them how to
  write a `swing2mcp-test` test for a scenario they walked through. Setup asks; in scripts pass
  `-Dswing2mcp.skill=true`. `swing2mcp:uninstall` removes it.
- Each release has an MCPB bundle (`swing2mcp-<version>.mcpb`), the form in which the official MCP Registry
  lists a server.

### Changed

- `click` moves the mouse to its point before it presses, as a real mouse does (`drag` already did). The
  application gets mouse-entered and mouse-moved first, and the component the mouse was over before gets
  mouse-exited, which matters for applications that act on where the mouse is, such as a drawing program
  that places a shape where the mouse was last seen.
- `click` and `hover` act on a point of the window, as a real mouse does. A component that is scrolled
  out of view is scrolled into view first, a click on a label inside a clickable panel reaches the panel,
  and a component that is covered by something else is no longer clicked through: the click is refused
  and says what is on top.
- `stop_app` only stops applications that have the swing2mcp agent. Any other process id is refused, so a
  wrong number cannot end an unrelated program. Its description now says that unsaved work is lost.

### Fixed

- `launch_app` also finds an application that is started with another `user.home` (to keep its settings
  apart): the agent is told where to register.
- On Windows, `launch_app` runs a command that both starts and ends with a quoted path.

## 0.1.0 - 2026-11-21

First public release, on Maven Central (`io.github.ibrahimcavdar`).

### Added

- **Seeing the application:** `snapshot` (text tree of the windows with refs and Java field names),
  `screenshot`, `read_items` (tables, lists, trees and combo boxes, page by page), `wait_for`.
- **Using it like a real user:** `click`, `type_text` and `press_key` with real mouse and key events that
  also work while the window is in the background; `select_option` including multiple selection with Ctrl
  and Shift; `select_menu`, `expand_node`, `handle_dialog`, and `dialog=` on actions to answer the dialog
  they open; `drag` for mouse drags and for drag and drop between components.
- Actions wait until the component can take input, and report exceptions the application did not handle.
- **Connecting:** `launch_app` and `stop_app`; `list_apps` and `connect_app` to attach to an application
  that is already running, without a restart.
- **Hot reload:** `hot_reload` applies recompiled classes to the running application, reloads only the
  classes whose code changed, rebuilds only the screens whose setup code changed, and rejects structural
  changes with an explanation. Works across the modules of a multi-module project.
- **Spring:** the agent finds the Spring context without touching the application; `spring_beans` and
  `open_spring_bean`.
- **Maven plugin:** `swing2mcp:setup` asks which AI tools to connect (Claude Code, Cursor, Codex,
  OpenCode), lists its changes before making them, and writes to the user's settings, not into the
  project; `swing2mcp:uninstall` removes everything again; `swing2mcp:run` starts the project's
  application with the agent.
- The agent, the MCP server and the Maven plugin run on Java 8 and newer; the MCP server has no
  dependencies.
- Two demo applications, without and with Spring.
- End-to-end tests that use the demo application through the MCP server; they run in `mvn install` and
  in CI.
- `SECURITY.md` with the security model and how to report a vulnerability.
- License: Apache License 2.0.
- Tested on Windows 11 and Linux, with Java 8, 21 and 25.

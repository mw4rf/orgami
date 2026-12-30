module orgami.app {
  requires orgami.orgcore;
  requires orgami.store;
  requires orgami.engine;
  requires javafx.base;
  requires javafx.graphics;
  requires javafx.controls;
  // The tray of the system, in orgami.app.platform only (DEC-041).
  requires java.desktop;
}

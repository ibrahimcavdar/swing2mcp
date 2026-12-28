module com.acme.fx {
    requires javafx.controls;
    requires javafx.fxml;
    requires javafx.swing;
    requires java.desktop;

    exports com.acme.fx to javafx.graphics;
    opens com.acme.fx to javafx.fxml;
}

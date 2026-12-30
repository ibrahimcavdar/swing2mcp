package io.github.ibrahimcavdar.swing2mcp.agent.fx;

import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.stage.PopupWindow;
import javafx.stage.Window;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/**
 * Images drawn by JavaFX itself, not taken from the screen: they work for covered and minimised windows. One
 * pixel is one unit of the x and y that click takes, on scaled displays too. Must run on the JavaFX thread.
 */
final class FxScreenshots {

    /** Beyond this, drawing takes seconds and hundreds of megabytes of the application's memory. */
    private static final int MAX_SIDE = 8192;
    private static final long MAX_PIXELS = 25000000;

    private FxScreenshots() {
    }

    /** The window a user would be looking at: modal dialog, then focused window, then the first one. */
    static Window defaultTarget() {
        Window modal = FxWindows.modal();
        if (modal != null) {
            return modal;
        }
        Window focused = FxWindows.focused();
        return focused != null ? focused : FxWindows.stages().isEmpty() ? null : FxWindows.stages().get(0);
    }

    /** The content of a window with its open menus and lists, without the title bar. */
    static BufferedImage render(Window window) {
        Scene scene = window.getScene();
        if (scene == null) {
            throw new IllegalArgumentException("The window has no content");
        }
        double width = scene.getWidth();
        double height = scene.getHeight();
        if (!(window instanceof PopupWindow)) {
            for (PopupWindow popup : FxWindows.popups(window)) {
                width = Math.max(width, x(popup) - x(window) + popup.getScene().getWidth());
                height = Math.max(height, y(popup) - y(window) + popup.getScene().getHeight());
            }
        }
        BufferedImage image = canvas("The window", width, height);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            WritableImage target = new WritableImage(pixels(scene.getWidth()), pixels(scene.getHeight()));
            g.drawImage(copy(scene.snapshot(target)), 0, 0, null);
            if (!(window instanceof PopupWindow)) {
                for (PopupWindow popup : FxWindows.popups(window)) {
                    SnapshotParameters params = new SnapshotParameters();
                    params.setFill(Color.TRANSPARENT);
                    Scene inner = popup.getScene();
                    params.setViewport(new Rectangle2D(0, 0, inner.getWidth(), inner.getHeight()));
                    g.drawImage(copy(inner.getRoot().snapshot(params, null)),
                            (int) Math.round(x(popup) - x(window)), (int) Math.round(y(popup) - y(window)), null);
                }
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    static BufferedImage render(Node node) {
        Bounds bounds = node.localToParent(Pointer.boundsOf(node));
        BufferedImage image = canvas(FxSteps.describe(node), bounds.getWidth(), bounds.getHeight());
        SnapshotParameters params = new SnapshotParameters();
        params.setFill(background(node));
        params.setViewport(new Rectangle2D(bounds.getMinX(), bounds.getMinY(), Math.max(1, bounds.getWidth()),
                Math.max(1, bounds.getHeight())));
        params.setDepthBuffer(node instanceof javafx.scene.shape.Shape3D);
        Graphics2D g = image.createGraphics();
        try {
            g.drawImage(copy(node.snapshot(params, null)), 0, 0, null);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static double x(Window window) {
        return window.getX() + window.getScene().getX();
    }

    private static double y(Window window) {
        return window.getY() + window.getScene().getY();
    }

    private static int pixels(double size) {
        return Math.max(1, (int) Math.ceil(size));
    }

    private static BufferedImage canvas(String what, double width, double height) {
        if (width > MAX_SIDE || height > MAX_SIDE || width * height > MAX_PIXELS) {
            throw new IllegalArgumentException(what + " is too large for one image (" + pixels(width) + "x"
                    + pixels(height) + "); take a screenshot of something inside it, or of its window");
        }
        return new BufferedImage(pixels(width), pixels(height), BufferedImage.TYPE_INT_RGB);
    }

    /** By hand: the module with JavaFX's own conversion is often not there. */
    private static BufferedImage copy(WritableImage image) {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int[] argb = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), argb, 0, width);
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        copy.setRGB(0, 0, width, height, argb, 0, width);
        return copy;
    }

    /** What lies behind a node: the plain colour of the nearest container that has one, else the scene's. */
    private static Paint background(Node node) {
        Parent at = node.getParent();
        for (int i = 0; i < 1000 && at != null; i++) {
            if (at instanceof Region && ((Region) at).getBackground() != null) {
                for (BackgroundFill fill : ((Region) at).getBackground().getFills()) {
                    if (fill.getFill() instanceof Color && ((Color) fill.getFill()).isOpaque()) {
                        return fill.getFill();
                    }
                }
            }
            at = at.getParent();
        }
        Paint fill = node.getScene() == null ? null : node.getScene().getFill();
        return fill instanceof Color && ((Color) fill).isOpaque() ? fill : Color.WHITE;
    }
}

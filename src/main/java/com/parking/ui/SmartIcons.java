package com.parking.ui;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/**
 * Crisp Java2D vector icons for sidebar navigation and dashboard headers.
 */
public final class SmartIcons {

    public enum Kind {
        DASHBOARD, ENTRY, EXIT, SLOTS, RESERVATION, QR, EV, HISTORY, PAYMENT, ANALYTICS, EMPLOYEES, SETTINGS, LOGOUT, LOGO
    }

    private SmartIcons() {
    }

    public static Icon of(Kind kind, int size, Color color) {
        return new VectorIcon(kind, size, color);
    }

    private static class VectorIcon implements Icon {
        private final Kind kind;
        private final int size;
        private final Color color;

        VectorIcon(Kind kind, int size, Color color) {
            this.kind = kind;
            this.size = size;
            this.color = color;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.translate(x, y);
            g2.setColor(color);
            float stroke = Math.max(1.5f, size / 11f);
            g2.setStroke(new BasicStroke(stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int pad = Math.max(2, size / 7);
            int w = size - 2 * pad;
            int h = size - 2 * pad;

            switch (kind) {
                case LOGO -> {
                    g2.setColor(ThemeManager.EMERALD);
                    g2.fillRoundRect(1, 1, size - 2, size - 2, size / 3, size / 3);
                    g2.setColor(Color.WHITE);
                    g2.setStroke(new BasicStroke(Math.max(2f, size / 9f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    int px = size / 3;
                    g2.drawLine(px, size / 4, px, size * 3 / 4);
                    g2.drawArc(px - 2, size / 4, size / 3, size / 3, -90, 180);
                }
                case DASHBOARD -> {
                    int box = w / 2 - 1;
                    g2.drawRoundRect(pad, pad, box, box, 3, 3);
                    g2.drawRoundRect(pad + box + 2, pad, box, box, 3, 3);
                    g2.drawRoundRect(pad, pad + box + 2, box, box, 3, 3);
                    g2.drawRoundRect(pad + box + 2, pad + box + 2, box, box, 3, 3);
                }
                case ENTRY -> {
                    g2.drawRoundRect(pad + w / 3, pad, w * 2 / 3, h, 3, 3);
                    g2.drawLine(pad, pad + h / 2, pad + w * 2 / 3, pad + h / 2);
                    g2.drawLine(pad + w / 2, pad + h / 3, pad + w * 2 / 3, pad + h / 2);
                    g2.drawLine(pad + w / 2, pad + h * 2 / 3, pad + w * 2 / 3, pad + h / 2);
                }
                case EXIT -> {
                    g2.drawRoundRect(pad, pad, w * 2 / 3, h, 3, 3);
                    g2.drawLine(pad + w / 3, pad + h / 2, pad + w, pad + h / 2);
                    g2.drawLine(pad + w * 3 / 4, pad + h / 3, pad + w, pad + h / 2);
                    g2.drawLine(pad + w * 3 / 4, pad + h * 2 / 3, pad + w, pad + h / 2);
                }
                case SLOTS -> {
                    g2.drawRoundRect(pad, pad, w, h, 4, 4);
                    g2.drawLine(pad + w / 2, pad, pad + w / 2, pad + h);
                    g2.drawLine(pad, pad + h / 2, pad + w, pad + h / 2);
                }
                case RESERVATION -> {
                    g2.drawRoundRect(pad, pad + 2, w, h - 2, 3, 3);
                    g2.drawLine(pad, pad + h / 3 + 2, pad + w, pad + h / 3 + 2);
                    g2.drawLine(pad + w / 3, pad, pad + w / 3, pad + 4);
                    g2.drawLine(pad + w * 2 / 3, pad, pad + w * 2 / 3, pad + 4);
                }
                case QR -> {
                    int b = w / 3;
                    g2.drawRect(pad, pad, b, b);
                    g2.drawRect(pad + w - b, pad, b, b);
                    g2.drawRect(pad, pad + h - b, b, b);
                    g2.fillRect(pad + w - b + 1, pad + h - b + 1, b - 1, b - 1);
                }
                case EV -> {
                    int[] xs = {pad + w * 3 / 5, pad + w / 5, pad + w / 2, pad + w * 2 / 5, pad + w * 4 / 5, pad + w / 2};
                    int[] ys = {pad, pad + h / 2, pad + h / 2, pad + h, pad + h / 2, pad + h / 2};
                    g2.drawPolyline(xs, ys, xs.length);
                }
                case HISTORY -> {
                    g2.drawOval(pad, pad, w, h);
                    g2.drawLine(pad + w / 2, pad + h / 4, pad + w / 2, pad + h / 2);
                    g2.drawLine(pad + w / 2, pad + h / 2, pad + w * 3 / 4, pad + h * 2 / 3);
                }
                case PAYMENT -> {
                    g2.drawRoundRect(pad, pad + 2, w, h - 4, 3, 3);
                    g2.drawLine(pad, pad + h / 2 - 1, pad + w, pad + h / 2 - 1);
                }
                case ANALYTICS -> {
                    g2.drawLine(pad, pad + h, pad + w, pad + h);
                    g2.drawRect(pad + 2, pad + h / 2, w / 4, h / 2);
                    g2.drawRect(pad + w / 2 - w / 8, pad + h / 4, w / 4, h * 3 / 4);
                    g2.drawRect(pad + w - w / 4 - 2, pad, w / 4, h);
                }
                case EMPLOYEES -> {
                    g2.drawOval(pad + w / 4, pad, w / 2, w / 2);
                    g2.drawArc(pad, pad + h / 2, w, h / 2 + 2, 0, 180);
                }
                case SETTINGS -> {
                    g2.drawOval(pad + w / 4, pad + h / 4, w / 2, h / 2);
                    g2.drawOval(pad, pad, w, h);
                }
                case LOGOUT -> {
                    g2.drawArc(pad + 1, pad + 1, w - 2, h - 2, 45, 270);
                    g2.drawLine(pad + w / 2, pad, pad + w / 2, pad + h / 2);
                }
            }
            g2.dispose();
        }
    }
}

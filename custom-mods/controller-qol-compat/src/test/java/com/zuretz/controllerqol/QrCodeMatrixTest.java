package com.zuretz.controllerqol;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

public final class QrCodeMatrixTest {
    public static void main(String[] args) throws Exception {
        testBoundaryInputs();
        testVersionsAndOpticalDecode();
        System.out.println("QrCodeMatrixTest: ALL PASSED!");
    }

    private static void testBoundaryInputs() {
        assertTrue(QrCodeMatrix.encode(null) == null, "Null must return null");
        assertTrue(QrCodeMatrix.encode("") == null, "Empty must return null");
        assertTrue(QrCodeMatrix.encode("a".repeat(107)) == null, ">106 bytes must return null");

        QrCodeMatrix v1 = QrCodeMatrix.encode("http://10.0.0.1");
        assertTrue(v1 != null && v1.version() == 1 && v1.size() == 21, "15-byte URL must fit Version 1 (21x21)");

        QrCodeMatrix v5 = QrCodeMatrix.encode("a".repeat(106));
        assertTrue(v5 != null && v5.version() == 5 && v5.size() == 37, "106-byte text must fit Version 5 (37x37)");
    }

    private static void testVersionsAndOpticalDecode() throws Exception {
        List<String> samples = List.of(
                "http://10.0.0.1",
                "http://192.168.1.5:25580/?k=4829",
                "http://100.100.88.77:25580/?k=9012",
                "http://192.168.123.234:25580/?k=MyCustomPin2026!",
                "http://172.16.254.100:65535/?k=ABCDEFGHIJKLMNOP&mode=tailscale-extra-long-test-payload");

        File zbar = new File("/usr/bin/zbarimg");
        boolean hasZbar = zbar.canExecute();
        Path tmpDir = Files.createTempDirectory("qr-verify-");
        try {
            int idx = 0;
            for (String sample : samples) {
                QrCodeMatrix qr = QrCodeMatrix.encode(sample);
                assertTrue(qr != null, "Expected non-null QR for: " + sample);
                // Top-left, top-right, bottom-left finder centers (3,3), (size-4,3), (3,size-4) must be dark
                int s = qr.size();
                assertTrue(qr.isDark(3, 3), "Top-left finder center dark");
                assertTrue(qr.isDark(s - 4, 3), "Top-right finder center dark");
                assertTrue(qr.isDark(3, s - 4), "Bottom-left finder center dark");
                assertTrue(!qr.isDark(-1, 0) && !qr.isDark(0, s), "Out-of-bounds is light");

                if (hasZbar) {
                    Path png = tmpDir.resolve("qr_" + (idx++) + ".png");
                    renderPng(qr, 6, 4, png);
                    Process proc = new ProcessBuilder(
                            zbar.getAbsolutePath(), "--quiet", "--raw", "-Sdisable", "-Sqrcode.enable", png.toString())
                            .start();
                    String decoded = new String(proc.getInputStream().readAllBytes()).strip();
                    proc.getErrorStream().readAllBytes();
                    int code = proc.waitFor();
                    if (code != 0 || !sample.equals(decoded)) {
                        throw new AssertionError("zbarimg failed for <" + sample + "> (v" + qr.version()
                                + "): exit=" + code + ", decoded=<" + decoded + ">");
                    }
                }
            }
        } finally {
            try (var stream = Files.list(tmpDir)) {
                stream.forEach(p -> p.toFile().delete());
            }
            tmpDir.toFile().delete();
        }
    }

    private static void renderPng(QrCodeMatrix qr, int scale, int quiet, Path out) throws Exception {
        int dim = (qr.size() + quiet * 2) * scale;
        BufferedImage img = new BufferedImage(dim, dim, BufferedImage.TYPE_INT_RGB);
        for (int py = 0; py < dim; py++) {
            for (int px = 0; px < dim; px++) {
                int qx = px / scale - quiet;
                int qy = py / scale - quiet;
                img.setRGB(px, py, qr.isDark(qx, qy) ? 0x000000 : 0xFFFFFF);
            }
        }
        ImageIO.write(img, "PNG", out.toFile());
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
    }
}

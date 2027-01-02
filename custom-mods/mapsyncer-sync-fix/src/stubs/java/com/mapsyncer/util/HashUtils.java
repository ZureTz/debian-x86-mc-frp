package com.mapsyncer.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;

public class HashUtils {
    public static String computeFileHash(Path path) {
        try {
            byte[] bytes = Files.readAllBytes(path);
            if (bytes.length == 0) {
                return "00000000";
            }
            CRC32 crc = new CRC32();
            crc.update(bytes);
            return String.format("%08x", crc.getValue());
        } catch (IOException e) {
            return "00000000";
        }
    }

    public static boolean isValidHash(String hash) {
        return hash != null && !hash.isEmpty() && !"00000000".equals(hash);
    }

    public static boolean isValidRegionZip(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return false;
        }
        try {
            byte[] b = Files.readAllBytes(path);
            if (b.length < 22 || b[0] != 80 || b[1] != 75 || b[2] != 3 || b[3] != 4) {
                return false;
            }
            for (int i = b.length - 22; i >= 0; i--) {
                if (b[i] == 80 && b[i + 1] == 75 && b[i + 2] == 5 && b[i + 3] == 6) {
                    return true;
                }
            }
            return false;
        } catch (IOException e) {
            return false;
        }
    }
}

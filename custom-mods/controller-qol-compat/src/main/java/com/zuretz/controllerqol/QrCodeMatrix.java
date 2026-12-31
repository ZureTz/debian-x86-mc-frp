package com.zuretz.controllerqol;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Self-contained, zero-dependency ISO/IEC 18004 QR Code matrix encoder (Byte mode, ECC Level L,
 * Versions 1..5, up to 106 UTF-8 bytes) for rendering scannable pairing QR codes directly inside
 * the in-game Mod Menu configuration screen.
 */
public final class QrCodeMatrix {
    // Version 1..5 total data codewords at ECC Level L (single Reed-Solomon block for all v1..v5)
    private static final int[] DATA_CODEWORDS_L = {0, 19, 34, 55, 80, 108};
    // Version 1..5 ECC codewords per block at ECC Level L
    private static final int[] ECC_CODEWORDS_L = {0, 7, 10, 15, 20, 26};
    // Alignment pattern center coordinates for Versions 1..5
    private static final int[][] ALIGNMENT_CENTERS = {
            {},
            {},
            {6, 18},
            {6, 22},
            {6, 26},
            {6, 30}
    };

    private static final int[] GF_EXP = new int[512];
    private static final int[] GF_LOG = new int[256];

    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            GF_EXP[i] = x;
            GF_LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) {
                x ^= 0x11D;
            }
        }
        for (int i = 255; i < 512; i++) {
            GF_EXP[i] = GF_EXP[i - 255];
        }
    }

    private final int version;
    private final int size;
    private final boolean[][] modules;

    private QrCodeMatrix(int version, int size, boolean[][] modules) {
        this.version = version;
        this.size = size;
        this.modules = modules;
    }

    public int version() {
        return version;
    }

    public int size() {
        return size;
    }

    public boolean isDark(int x, int y) {
        if (x < 0 || x >= size || y < 0 || y >= size) {
            return false;
        }
        return modules[y][x];
    }

    /**
     * Encodes the given UTF-8 text into a QR Code matrix, or returns {@code null} if empty or > 106 bytes.
     */
    public static QrCodeMatrix encode(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        int ver = selectVersion(payload.length);
        if (ver < 0) {
            return null;
        }

        int dataCwCount = DATA_CODEWORDS_L[ver];
        int eccCwCount = ECC_CODEWORDS_L[ver];
        byte[] dataCw = buildDataCodewords(payload, dataCwCount);
        byte[] eccCw = computeReedSolomon(dataCw, eccCwCount);

        byte[] allCodewords = new byte[dataCwCount + eccCwCount];
        System.arraycopy(dataCw, 0, allCodewords, 0, dataCwCount);
        System.arraycopy(eccCw, 0, allCodewords, dataCwCount, eccCwCount);

        int dim = ver * 4 + 17;
        boolean[][] baseModules = new boolean[dim][dim];
        boolean[][] isFunction = new boolean[dim][dim];

        drawFunctionPatterns(ver, dim, baseModules, isFunction);
        placeDataBits(dim, baseModules, isFunction, allCodewords);

        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        boolean[][] bestGrid = null;

        for (int mask = 0; mask < 8; mask++) {
            boolean[][] candidate = cloneGrid(baseModules);
            applyMask(dim, candidate, isFunction, mask);
            drawFormatBits(dim, candidate, mask);
            int penalty = computePenalty(dim, candidate);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestMask = mask;
                bestGrid = candidate;
            }
        }

        if (bestGrid == null) {
            bestGrid = baseModules;
            drawFormatBits(dim, bestGrid, bestMask);
        }
        return new QrCodeMatrix(ver, dim, bestGrid);
    }

    private static int selectVersion(int byteLen) {
        for (int v = 1; v <= 5; v++) {
            // Byte mode overhead in v1..9: 4-bit mode + 8-bit length = 12 bits -> capacity = dataCw - 2 (plus 4 bits)
            int maxBytes = (DATA_CODEWORDS_L[v] * 8 - 12) / 8;
            if (byteLen <= maxBytes) {
                return v;
            }
        }
        return -1;
    }

    private static byte[] buildDataCodewords(byte[] payload, int dataCwCount) {
        int capacityBits = dataCwCount * 8;
        int[] bits = new int[capacityBits];
        int bitPos = 0;

        // Mode indicator for Byte mode: 0100
        bitPos = appendBits(bits, bitPos, 0b0100, 4);
        // Character count indicator (8 bits for versions 1..9)
        bitPos = appendBits(bits, bitPos, payload.length, 8);
        // Payload bytes
        for (byte b : payload) {
            bitPos = appendBits(bits, bitPos, b & 0xFF, 8);
        }
        // Terminator (up to 4 zero bits)
        int term = Math.min(4, capacityBits - bitPos);
        bitPos += term;
        // Pad to byte boundary
        while ((bitPos & 7) != 0 && bitPos < capacityBits) {
            bitPos++;
        }
        // Pad alternating 0xEC, 0x11 codewords
        int padIdx = 0;
        while (bitPos < capacityBits) {
            int padByte = (padIdx % 2 == 0) ? 0xEC : 0x11;
            bitPos = appendBits(bits, bitPos, padByte, 8);
            padIdx++;
        }

        byte[] out = new byte[dataCwCount];
        for (int i = 0; i < dataCwCount; i++) {
            int val = 0;
            for (int b = 0; b < 8; b++) {
                val = (val << 1) | bits[i * 8 + b];
            }
            out[i] = (byte) val;
        }
        return out;
    }

    private static int appendBits(int[] dest, int pos, int val, int len) {
        for (int i = len - 1; i >= 0; i--) {
            dest[pos++] = (val >>> i) & 1;
        }
        return pos;
    }

    private static byte[] computeReedSolomon(byte[] data, int degree) {
        // Build generator polynomial coefficients g[0..degree-1] (monic leading x^degree omitted)
        int[] gen = new int[degree];
        gen[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                gen[j] = gfMul(gen[j], root);
                if (j + 1 < degree) {
                    gen[j] ^= gen[j + 1];
                }
            }
            root = gfMul(root, 0x02);
        }

        int[] rem = new int[degree];
        for (byte datum : data) {
            int factor = (datum & 0xFF) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, degree - 1);
            rem[degree - 1] = 0;
            for (int j = 0; j < degree; j++) {
                rem[j] ^= gfMul(gen[j], factor);
            }
        }

        byte[] out = new byte[degree];
        for (int i = 0; i < degree; i++) {
            out[i] = (byte) rem[i];
        }
        return out;
    }

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) {
            return 0;
        }
        return GF_EXP[GF_LOG[a] + GF_LOG[b]];
    }

    private static void drawFunctionPatterns(int ver, int dim, boolean[][] modules, boolean[][] isFunction) {
        // Timing patterns along row 6 and col 6
        for (int i = 0; i < dim; i++) {
            setFunctionModule(dim, modules, isFunction, 6, i, i % 2 == 0);
            setFunctionModule(dim, modules, isFunction, i, 6, i % 2 == 0);
        }

        // Three 7x7 finder patterns + white separators (drawn centered at (3,3), (dim-4,3), (3,dim-4))
        drawFinderPattern(dim, modules, isFunction, 3, 3);
        drawFinderPattern(dim, modules, isFunction, dim - 4, 3);
        drawFinderPattern(dim, modules, isFunction, 3, dim - 4);

        // Alignment patterns (skip corners overlapping finder patterns)
        int[] centers = ALIGNMENT_CENTERS[ver];
        for (int i = 0; i < centers.length; i++) {
            for (int j = 0; j < centers.length; j++) {
                if ((i == 0 && j == 0)
                        || (i == 0 && j == centers.length - 1)
                        || (i == centers.length - 1 && j == 0)) {
                    continue;
                }
                drawAlignmentPattern(dim, modules, isFunction, centers[i], centers[j]);
            }
        }

        // Reserve format info modules (and dark module at (8, dim - 8))
        for (int i = 0; i <= 8; i++) {
            if (i != 6) {
                setFunctionModule(dim, modules, isFunction, 8, i, false);
                setFunctionModule(dim, modules, isFunction, i, 8, false);
            }
        }
        for (int i = 0; i < 8; i++) {
            setFunctionModule(dim, modules, isFunction, dim - 1 - i, 8, false);
        }
        for (int i = 0; i < 7; i++) {
            setFunctionModule(dim, modules, isFunction, 8, dim - 1 - i, false);
        }
        // Always-dark module
        setFunctionModule(dim, modules, isFunction, 8, dim - 8, true);
    }

    private static void drawFinderPattern(
            int dim, boolean[][] modules, boolean[][] isFunction, int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx;
                int y = cy + dy;
                if (x >= 0 && x < dim && y >= 0 && y < dim) {
                    int dist = Math.max(Math.abs(dx), Math.abs(dy));
                    boolean dark = (dist != 2 && dist != 4);
                    setFunctionModule(dim, modules, isFunction, x, y, dark);
                }
            }
        }
    }

    private static void drawAlignmentPattern(
            int dim, boolean[][] modules, boolean[][] isFunction, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFunctionModule(dim, modules, isFunction, cx + dx, cy + dy, dist != 1);
            }
        }
    }

    private static void setFunctionModule(
            int dim, boolean[][] modules, boolean[][] isFunction, int x, int y, boolean dark) {
        if (x >= 0 && x < dim && y >= 0 && y < dim) {
            modules[y][x] = dark;
            isFunction[y][x] = true;
        }
    }

    private static void placeDataBits(
            int dim, boolean[][] modules, boolean[][] isFunction, byte[] allCodewords) {
        int totalBits = allCodewords.length * 8;
        int bitIdx = 0;
        boolean upward = true;

        for (int right = dim - 1; right >= 1; right -= 2) {
            if (right == 6) {
                right = 5;
            }
            for (int step = 0; step < dim; step++) {
                int y = upward ? (dim - 1 - step) : step;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (!isFunction[y][x]) {
                        boolean dark = false;
                        if (bitIdx < totalBits) {
                            dark = (((allCodewords[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) != 0);
                            bitIdx++;
                        }
                        modules[y][x] = dark;
                    }
                }
            }
            upward = !upward;
        }
    }

    private static void applyMask(int dim, boolean[][] modules, boolean[][] isFunction, int mask) {
        for (int y = 0; y < dim; y++) {
            for (int x = 0; x < dim; x++) {
                if (!isFunction[y][x] && maskBit(mask, x, y)) {
                    modules[y][x] = !modules[y][x];
                }
            }
        }
    }

    private static boolean maskBit(int mask, int x, int y) {
        return switch (mask) {
            case 0 -> (y + x) % 2 == 0;
            case 1 -> y % 2 == 0;
            case 2 -> x % 3 == 0;
            case 3 -> (y + x) % 3 == 0;
            case 4 -> (y / 2 + x / 3) % 2 == 0;
            case 5 -> (y * x) % 2 + (y * x) % 3 == 0;
            case 6 -> ((y * x) % 2 + (y * x) % 3) % 2 == 0;
            case 7 -> ((y + x) % 2 + (y * x) % 3) % 2 == 0;
            default -> false;
        };
    }

    private static void drawFormatBits(int dim, boolean[][] modules, int mask) {
        // ECC Level L format indicator = 0b01
        int data = (0b01 << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ (((rem >>> 9) & 1) * 0x537);
        }
        int bits = ((data << 10) | rem) ^ 0x5412;

        // First copy around top-left finder
        for (int i = 0; i <= 5; i++) {
            modules[i][8] = getBit(bits, i);
        }
        modules[7][8] = getBit(bits, 6);
        modules[8][8] = getBit(bits, 7);
        modules[8][7] = getBit(bits, 8);
        for (int i = 9; i < 15; i++) {
            modules[8][14 - i] = getBit(bits, i);
        }

        // Second copy split across top-right and bottom-left
        for (int i = 0; i < 8; i++) {
            modules[8][dim - 1 - i] = getBit(bits, i);
        }
        for (int i = 8; i < 15; i++) {
            modules[dim - 15 + i][8] = getBit(bits, i);
        }
        modules[dim - 8][8] = true;
    }

    private static boolean getBit(int val, int idx) {
        return ((val >>> idx) & 1) != 0;
    }

    private static int computePenalty(int dim, boolean[][] m) {
        int penalty = 0;

        // N1: Adjacent modules in row/col of same color (5+ consecutive)
        for (int y = 0; y < dim; y++) {
            int runLen = 1;
            for (int x = 1; x < dim; x++) {
                if (m[y][x] == m[y][x - 1]) {
                    runLen++;
                    if (runLen == 5) {
                        penalty += 3;
                    } else if (runLen > 5) {
                        penalty += 1;
                    }
                } else {
                    runLen = 1;
                }
            }
        }
        for (int x = 0; x < dim; x++) {
            int runLen = 1;
            for (int y = 1; y < dim; y++) {
                if (m[y][x] == m[y - 1][x]) {
                    runLen++;
                    if (runLen == 5) {
                        penalty += 3;
                    } else if (runLen > 5) {
                        penalty += 1;
                    }
                } else {
                    runLen = 1;
                }
            }
        }

        // N2: 2x2 blocks of same color
        for (int y = 0; y < dim - 1; y++) {
            for (int x = 0; x < dim - 1; x++) {
                boolean c = m[y][x];
                if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) {
                    penalty += 3;
                }
            }
        }

        // N3: Finder-like 1:1:3:1:1 patterns preceded or followed by 4 light modules
        for (int y = 0; y < dim; y++) {
            for (int x = 0; x <= dim - 11; x++) {
                if (matchesFinderLikeRow(m[y], x)) {
                    penalty += 40;
                }
            }
        }
        for (int x = 0; x < dim; x++) {
            for (int y = 0; y <= dim - 11; y++) {
                if (matchesFinderLikeCol(m, x, y)) {
                    penalty += 40;
                }
            }
        }

        // N4: Balance of dark modules
        int dark = 0;
        for (int y = 0; y < dim; y++) {
            for (int x = 0; x < dim; x++) {
                if (m[y][x]) {
                    dark++;
                }
            }
        }
        int total = dim * dim;
        int k = Math.abs(dark * 20 - total * 10) / total;
        penalty += k * 10;
        return penalty;
    }

    private static boolean matchesFinderLikeRow(boolean[] row, int o) {
        boolean p1 = row[o] && !row[o + 1] && row[o + 2] && row[o + 3] && row[o + 4]
                && !row[o + 5] && row[o + 6] && !row[o + 7] && !row[o + 8] && !row[o + 9] && !row[o + 10];
        boolean p2 = !row[o] && !row[o + 1] && !row[o + 2] && !row[o + 3]
                && row[o + 4] && !row[o + 5] && row[o + 6] && row[o + 7] && row[o + 8] && !row[o + 9] && row[o + 10];
        return p1 || p2;
    }

    private static boolean matchesFinderLikeCol(boolean[][] m, int x, int o) {
        boolean p1 = m[o][x] && !m[o + 1][x] && m[o + 2][x] && m[o + 3][x] && m[o + 4][x]
                && !m[o + 5][x] && m[o + 6][x] && !m[o + 7][x] && !m[o + 8][x] && !m[o + 9][x] && !m[o + 10][x];
        boolean p2 = !m[o][x] && !m[o + 1][x] && !m[o + 2][x] && !m[o + 3][x]
                && m[o + 4][x] && !m[o + 5][x] && m[o + 6][x] && m[o + 7][x] && m[o + 8][x]
                && !m[o + 9][x] && m[o + 10][x];
        return p1 || p2;
    }

    private static boolean[][] cloneGrid(boolean[][] src) {
        boolean[][] out = new boolean[src.length][];
        for (int i = 0; i < src.length; i++) {
            out[i] = Arrays.copyOf(src[i], src[i].length);
        }
        return out;
    }
}

package model;

import java.nio.charset.StandardCharsets;

/**
 * Self-contained ISO/IEC 18004 QR Code matrix encoder (Byte mode, Versions 1-5, EC Level L).
 */
public final class QrMatrixGenerator {
    // Format information bits for EC Level L (01) and masks 0..7 after XOR with 0x5412
    private static final int[] FORMAT_INFO_L = {
            0x77C4, 0x72F3, 0x7DAA, 0x789D, 0x662F, 0x6318, 0x6C41, 0x6976
    };
    private static final int[] DATA_CODEWORDS_L = {0, 19, 34, 55, 80, 108};
    private static final int[] EC_CODEWORDS_L = {0, 7, 10, 15, 20, 26};
    private static final int[] ALIGN_POS = {0, 0, 18, 22, 26, 30};

    private QrMatrixGenerator() {
    }

    public static boolean[][] encode(String text) {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        int version = pickVersion(payload.length);
        int size = 17 + 4 * version;
        int dataCount = DATA_CODEWORDS_L[version];
        int ecCount = EC_CODEWORDS_L[version];

        byte[] data = buildDataCodewords(payload, dataCount);
        byte[] ec = computeReedSolomon(data, ecCount);
        byte[] all = new byte[data.length + ec.length];
        System.arraycopy(data, 0, all, 0, data.length);
        System.arraycopy(ec, 0, all, data.length, ec.length);

        boolean[][] best = null;
        int bestPenalty = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            boolean[][] m = renderCandidate(version, size, all, mask);
            int p = computePenalty(m, size);
            if (p < bestPenalty) {
                bestPenalty = p;
                best = m;
            }
        }
        return best;
    }

    private static int pickVersion(int byteLen) {
        for (int v = 1; v <= 5; v++) {
            // 4-bit mode + 8-bit length (12 bits) -> fits in floor((dataCount*8 - 12)/8)
            int maxBytes = DATA_CODEWORDS_L[v] - 2;
            if (byteLen <= maxBytes) {
                return v;
            }
        }
        throw new IllegalArgumentException("QR payload too long (" + byteLen + " bytes, max 106)");
    }

    private static byte[] buildDataCodewords(byte[] payload, int dataCount) {
        int totalBits = dataCount * 8;
        boolean[] bits = new boolean[totalBits];
        int idx = 0;
        // Mode 0100 (Byte)
        idx = appendBits(bits, idx, 0b0100, 4);
        // Character count indicator (8 bits for V1-V9)
        idx = appendBits(bits, idx, payload.length, 8);
        for (byte b : payload) {
            idx = appendBits(bits, idx, b & 0xFF, 8);
        }
        // Terminator up to 4 zero bits
        int term = Math.min(4, totalBits - idx);
        idx += term;
        // Pad to byte boundary
        while (idx % 8 != 0) {
            idx++;
        }
        byte[] out = new byte[dataCount];
        for (int i = 0; i < idx / 8; i++) {
            int val = 0;
            for (int b = 0; b < 8; b++) {
                if (bits[i * 8 + b]) val |= (1 << (7 - b));
            }
            out[i] = (byte) val;
        }
        int padIdx = 0;
        for (int i = idx / 8; i < dataCount; i++) {
            out[i] = (byte) (padIdx++ % 2 == 0 ? 0xEC : 0x11);
        }
        return out;
    }

    private static int appendBits(boolean[] buf, int pos, int val, int count) {
        for (int i = count - 1; i >= 0; i--) {
            buf[pos++] = ((val >>> i) & 1) != 0;
        }
        return pos;
    }

    private static boolean[][] renderCandidate(int version, int size, byte[] allCodewords, int mask) {
        boolean[][] grid = new boolean[size][size];
        boolean[][] isFn = new boolean[size][size];

        placeFinder(grid, isFn, 0, 0);
        placeFinder(grid, isFn, size - 7, 0);
        placeFinder(grid, isFn, 0, size - 7);
        if (version >= 2) {
            placeAlignment(grid, isFn, ALIGN_POS[version], ALIGN_POS[version]);
        }

        // Timing patterns
        for (int i = 8; i < size - 8; i++) {
            boolean dark = (i % 2 == 0);
            grid[6][i] = dark;
            isFn[6][i] = true;
            grid[i][6] = dark;
            isFn[i][6] = true;
        }

        // Dark module
        grid[4 * version + 9][8] = true;
        isFn[4 * version + 9][8] = true;

        // Format info around finders
        writeFormatBits(grid, isFn, size, FORMAT_INFO_L[mask]);

        // Zigzag data placement
        int bitIdx = 0;
        int totalBits = allCodewords.length * 8;
        int dir = -1;
        for (int col = size - 1; col > 0; col -= 2) {
            if (col == 6) col--;
            for (int step = 0; step < size; step++) {
                int r = (dir < 0) ? (size - 1 - step) : step;
                for (int cOff = 0; cOff < 2; cOff++) {
                    int c = col - cOff;
                    if (!isFn[r][c]) {
                        boolean bit = false;
                        if (bitIdx < totalBits) {
                            bit = ((allCodewords[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) != 0;
                            bitIdx++;
                        }
                        grid[r][c] = bit ^ maskBit(mask, r, c);
                    }
                }
            }
            dir = -dir;
        }
        return grid;
    }

    private static void writeFormatBits(boolean[][] grid, boolean[][] isFn, int size, int fmt) {
        // ISO 18004 format bits 14 down to 0
        for (int i = 0; i <= 5; i++) {
            setFn(grid, isFn, 8, i, bit(fmt, 14 - i));
        }
        setFn(grid, isFn, 8, 7, bit(fmt, 8));
        setFn(grid, isFn, 8, 8, bit(fmt, 7));
        setFn(grid, isFn, 7, 8, bit(fmt, 6));
        for (int i = 0; i <= 5; i++) {
            setFn(grid, isFn, 5 - i, 8, bit(fmt, 5 - i));
        }
        for (int i = 0; i <= 6; i++) {
            setFn(grid, isFn, size - 1 - i, 8, bit(fmt, 14 - i));
        }
        for (int i = 7; i <= 14; i++) {
            setFn(grid, isFn, 8, size - 15 + i, bit(fmt, 14 - i));
        }
    }

    private static boolean bit(int val, int shift) {
        return ((val >>> shift) & 1) != 0;
    }

    private static void setFn(boolean[][] grid, boolean[][] isFn, int r, int c, boolean val) {
        grid[r][c] = val;
        isFn[r][c] = true;
    }

    private static void placeFinder(boolean[][] grid, boolean[][] isFn, int top, int left) {
        int size = grid.length;
        for (int dr = -1; dr <= 7; dr++) {
            for (int dc = -1; dc <= 7; dc++) {
                int r = top + dr;
                int c = left + dc;
                if (r < 0 || r >= size || c < 0 || c >= size) continue;
                boolean dark = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6
                        && (dr == 0 || dr == 6 || dc == 0 || dc == 6 || (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4));
                setFn(grid, isFn, r, c, dark);
            }
        }
    }

    private static void placeAlignment(boolean[][] grid, boolean[][] isFn, int cr, int cc) {
        for (int dr = -2; dr <= 2; dr++) {
            for (int dc = -2; dc <= 2; dc++) {
                boolean dark = Math.abs(dr) == 2 || Math.abs(dc) == 2 || (dr == 0 && dc == 0);
                setFn(grid, isFn, cr + dr, cc + dc, dark);
            }
        }
    }

    private static boolean maskBit(int mask, int r, int c) {
        return switch (mask) {
            case 0 -> ((r + c) % 2) == 0;
            case 1 -> (r % 2) == 0;
            case 2 -> (c % 3) == 0;
            case 3 -> ((r + c) % 3) == 0;
            case 4 -> (((r / 2) + (c / 3)) % 2) == 0;
            case 5 -> (((r * c) % 2) + ((r * c) % 3)) == 0;
            case 6 -> ((((r * c) % 2) + ((r * c) % 3)) % 2) == 0;
            case 7 -> ((((r + c) % 2) + ((r * c) % 3)) % 2) == 0;
            default -> false;
        };
    }

    private static int computePenalty(boolean[][] m, int size) {
        int pen = 0;
        for (int r = 0; r < size; r++) {
            int runRow = 1;
            int runCol = 1;
            for (int c = 1; c < size; c++) {
                runRow = (m[r][c] == m[r][c - 1]) ? runRow + 1 : 1;
                if (runRow == 5) pen += 3;
                else if (runRow > 5) pen += 1;

                runCol = (m[c][r] == m[c - 1][r]) ? runCol + 1 : 1;
                if (runCol == 5) pen += 3;
                else if (runCol > 5) pen += 1;
            }
        }
        for (int r = 0; r < size - 1; r++) {
            for (int c = 0; c < size - 1; c++) {
                boolean b = m[r][c];
                if (m[r][c + 1] == b && m[r + 1][c] == b && m[r + 1][c + 1] == b) {
                    pen += 3;
                }
            }
        }
        return pen;
    }

    private static byte[] computeReedSolomon(byte[] data, int ecCount) {
        int[] gen = rsGenerator(ecCount);
        int[] rem = new int[ecCount];
        for (byte d : data) {
            int factor = (d & 0xFF) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ecCount - 1);
            rem[ecCount - 1] = 0;
            if (factor != 0) {
                for (int j = 0; j < ecCount; j++) {
                    rem[j] ^= gfMul(gen[j], factor);
                }
            }
        }
        byte[] out = new byte[ecCount];
        for (int i = 0; i < ecCount; i++) out[i] = (byte) rem[i];
        return out;
    }

    private static int[] rsGenerator(int deg) {
        int[] poly = new int[deg];
        poly[deg - 1] = 1;
        int root = 1;
        for (int i = 0; i < deg; i++) {
            for (int j = 0; j < deg; j++) {
                poly[j] = gfMul(poly[j], root);
                if (j + 1 < deg) poly[j] ^= poly[j + 1];
            }
            root = gfMul(root, 2);
        }
        return poly;
    }

    private static int gfMul(int x, int y) {
        int r = 0;
        for (int bit = 7; bit >= 0; bit--) {
            r = (r << 1) ^ ((r >>> 7) * 0x11D);
            if (((y >>> bit) & 1) != 0) r ^= x;
        }
        return r;
    }
}

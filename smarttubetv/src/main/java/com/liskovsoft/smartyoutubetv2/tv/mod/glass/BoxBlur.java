package com.liskovsoft.smartyoutubetv2.tv.mod.glass;

/**
 * MOD: three passes of a box blur are a close approximation of a gaussian blur.<br/>
 * Works in place on opaque ARGB pixels. Meant for tiny bitmaps (about 200x100), where it takes around a millisecond.
 */
final class BoxBlur {
    private int[] mTemp;

    void blur(int[] pixels, int width, int height, int radius, int passes) {
        if (radius < 1) {
            return;
        }

        if (mTemp == null || mTemp.length != pixels.length) {
            mTemp = new int[pixels.length];
        }

        for (int i = 0; i < passes; i++) {
            horizontal(pixels, mTemp, width, height, radius);
            vertical(mTemp, pixels, width, height, radius);
        }
    }

    private static void horizontal(int[] src, int[] dst, int width, int height, int radius) {
        int window = radius * 2 + 1;

        for (int y = 0; y < height; y++) {
            int row = y * width;
            int r = 0, g = 0, b = 0;

            for (int i = -radius; i <= radius; i++) {
                int p = src[row + clamp(i, width)];
                r += (p >> 16) & 0xFF;
                g += (p >> 8) & 0xFF;
                b += p & 0xFF;
            }

            for (int x = 0; x < width; x++) {
                dst[row + x] = 0xFF000000 | ((r / window) << 16) | ((g / window) << 8) | (b / window);

                int out = src[row + clamp(x - radius, width)];
                int in = src[row + clamp(x + radius + 1, width)];
                r += ((in >> 16) & 0xFF) - ((out >> 16) & 0xFF);
                g += ((in >> 8) & 0xFF) - ((out >> 8) & 0xFF);
                b += (in & 0xFF) - (out & 0xFF);
            }
        }
    }

    private static void vertical(int[] src, int[] dst, int width, int height, int radius) {
        int window = radius * 2 + 1;

        for (int x = 0; x < width; x++) {
            int r = 0, g = 0, b = 0;

            for (int i = -radius; i <= radius; i++) {
                int p = src[clamp(i, height) * width + x];
                r += (p >> 16) & 0xFF;
                g += (p >> 8) & 0xFF;
                b += p & 0xFF;
            }

            for (int y = 0; y < height; y++) {
                dst[y * width + x] = 0xFF000000 | ((r / window) << 16) | ((g / window) << 8) | (b / window);

                int out = src[clamp(y - radius, height) * width + x];
                int in = src[clamp(y + radius + 1, height) * width + x];
                r += ((in >> 16) & 0xFF) - ((out >> 16) & 0xFF);
                g += ((in >> 8) & 0xFF) - ((out >> 8) & 0xFF);
                b += (in & 0xFF) - (out & 0xFF);
            }
        }
    }

    private static int clamp(int value, int size) {
        return value < 0 ? 0 : (value >= size ? size - 1 : value);
    }
}

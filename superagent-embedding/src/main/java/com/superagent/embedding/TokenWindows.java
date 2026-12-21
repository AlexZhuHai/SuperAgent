package com.superagent.embedding;

import java.util.ArrayList;
import java.util.List;

/**
 * Cuts a text's tokens into the inputs a small model can take. Such a model reads at most a few hundred tokens, and a
 * chunk of Chinese text is often longer; what doesn't fit is not dropped but read as further windows of even length,
 * each carrying the same prefix and the model's start and end tokens.
 */
final class TokenWindows {

    private TokenWindows() {
    }

    /** {@code [start, prefix…, body slice…, end]} windows of at most {@code max} tokens; one window for an empty body. */
    static List<long[]> of(long[] prefix, long[] body, int max, long start, long end) {
        int room = max - prefix.length - 2;
        if (room < 1) {
            throw new IllegalArgumentException("the prefix leaves no room for text in " + max + " tokens");
        }
        int count = Math.max(1, (body.length + room - 1) / room);
        int each = (body.length + count - 1) / count;
        List<long[]> out = new ArrayList<>(count);
        for (int w = 0; w < count; w++) {
            int from = Math.min(body.length, w * each);
            int to = Math.min(body.length, from + each);
            long[] ids = new long[prefix.length + (to - from) + 2];
            ids[0] = start;
            System.arraycopy(prefix, 0, ids, 1, prefix.length);
            System.arraycopy(body, from, ids, 1 + prefix.length, to - from);
            ids[ids.length - 1] = end;
            out.add(ids);
        }
        return out;
    }

    /** The windows' vectors as one: their mean, at unit length (a long chunk still gets a single vector). */
    static float[] mean(List<float[]> vectors) {
        float[] sum = new float[vectors.get(0).length];
        for (float[] v : vectors) {
            for (int i = 0; i < sum.length; i++) {
                sum[i] += v[i];
            }
        }
        return unit(sum);
    }

    static float[] unit(float[] v) {
        double length = 0;
        for (float x : v) {
            length += x * x;
        }
        length = Math.sqrt(length);
        if (length > 0) {
            for (int i = 0; i < v.length; i++) {
                v[i] /= (float) length;
            }
        }
        return v;
    }
}

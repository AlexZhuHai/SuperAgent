package com.superagent.embedding;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

class TokenWindowsTest {

    @Test
    void aShortTextIsOneWindowWithItsPrefixBetweenStartAndEnd() {
        assertThat(TokenWindows.of(new long[]{7, 8}, new long[]{1, 2, 3}, 512, 0, 2))
                .containsExactly(new long[]{0, 7, 8, 1, 2, 3, 2});
        assertThat(TokenWindows.of(new long[]{7}, new long[0], 512, 0, 2)).containsExactly(new long[]{0, 7, 2});
    }

    @Test
    void aLongTextIsCutEvenlyAndNothingIsDropped() {
        long[] body = LongStream.range(100, 100 + 1300).toArray();
        List<long[]> windows = TokenWindows.of(new long[]{7, 8}, body, 512, 0, 2);

        assertThat(windows).hasSize(3).allSatisfy(w -> {
            assertThat(w.length).isLessThanOrEqualTo(512);
            assertThat(w).startsWith(0, 7, 8).endsWith(2);
        });
        // Even lengths (434, 434, 432), not two full windows and a scrap; together they are the whole text, in order.
        assertThat(windows).extracting(w -> w.length - 4).containsExactly(434, 434, 432);
        long[] joined = windows.stream().flatMapToLong(w -> LongStream.of(w).skip(3).limit(w.length - 4)).toArray();
        assertThat(joined).containsExactly(body);
    }

    @Test
    void theWindowsVectorsBecomeOneOfUnitLength() {
        float[] mean = TokenWindows.mean(List.of(new float[]{1, 0}, new float[]{0, 1}));
        assertThat(mean[0]).isEqualTo(mean[1]);
        assertThat(Math.hypot(mean[0], mean[1])).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-6));
    }
}

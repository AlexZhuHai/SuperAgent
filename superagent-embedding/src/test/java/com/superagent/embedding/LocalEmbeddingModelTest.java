package com.superagent.embedding;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** With the real model: set SUPERAGENT_EMBEDDING_MODEL_DIR to the directory holding model.onnx and tokenizer.json. */
@EnabledIfEnvironmentVariable(named = "SUPERAGENT_EMBEDDING_MODEL_DIR", matches = ".+")
class LocalEmbeddingModelTest {

    private static double cosine(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    @Test
    void aQuestionIsClosestToThePassageThatAnswersItEvenAtTheEndOfALongOne() throws Exception {
        try (LocalEmbeddingModel model = LocalEmbeddingModel.load(
                Path.of(System.getenv("SUPERAGENT_EMBEDDING_MODEL_DIR")), 2)) {
            String filler = "本文档由项目组维护，内容会随版本更新，阅读时请以最新修订为准。".repeat(23); // a full 800-character chunk: over 512 tokens
            List<float[]> passages = model.embed(List.of(
                    filler + "生产库每天凌晨两点做一次全量备份，保留三十天。",
                    filler + "出差住宿费一线城市每晚不超过六百元。",
                    "public static <T> T retry(Supplier<T> call, int attempts, Duration backoff) { /* exponential backoff */ }"),
                    false);
            assertThat(passages).allSatisfy(v -> assertThat(v).hasSize(384));

            float[] backup = model.embed(List.of("生产数据多久备份一次"), true).get(0);
            assertThat(cosine(backup, passages.get(0))).isGreaterThan(cosine(backup, passages.get(1)))
                    .isGreaterThan(cosine(backup, passages.get(2)));
            // Asked in the code's own language: a Chinese question still leans to Chinese prose over bare code.
            float[] retry = model.embed(List.of("retry a call with exponential backoff"), true).get(0);
            assertThat(cosine(retry, passages.get(2))).isGreaterThan(cosine(retry, passages.get(0)));
        }
    }
}

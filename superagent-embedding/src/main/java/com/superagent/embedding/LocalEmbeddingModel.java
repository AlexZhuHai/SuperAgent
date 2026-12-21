package com.superagent.embedding;

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.LongBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * multilingual-e5-small (MIT, 384 dimensions, 512 tokens) run in this process from {@code model.onnx} and
 * {@code tokenizer.json} in a directory. A text is embedded as what is searched ({@code passage: }) or as what
 * someone searches with ({@code query: }): the model was trained with those prefixes and ranks poorly without them.
 * One run at a time: indexing a pile of files must not take every core from the server it lives in.
 */
public final class LocalEmbeddingModel implements AutoCloseable {

    public static final String NAME = "multilingual-e5-small";
    public static final String MODEL_FILE = "model.onnx";
    public static final String TOKENIZER_FILE = "tokenizer.json";

    static final int MAX_TOKENS = 512;
    /** XLM-RoBERTa's start and end of a sequence. */
    private static final long START = 0;
    private static final long END = 2;
    private static final Logger log = LoggerFactory.getLogger(LocalEmbeddingModel.class);

    private final OrtEnvironment env;
    private final OrtSession session;
    private final HuggingFaceTokenizer tokenizer;
    private final boolean tokenTypes;
    private final long[] passage;
    private final long[] query;

    private LocalEmbeddingModel(OrtEnvironment env, OrtSession session, HuggingFaceTokenizer tokenizer) {
        this.env = env;
        this.session = session;
        this.tokenizer = tokenizer;
        this.tokenTypes = session.getInputNames().contains("token_type_ids");
        this.passage = tokens("passage: ");
        this.query = tokens("query: ");
    }

    /** Whether {@code dir} holds the model's two files. */
    public static boolean present(Path dir) {
        return dir != null && Files.isRegularFile(dir.resolve(MODEL_FILE))
                && Files.isRegularFile(dir.resolve(TOKENIZER_FILE));
    }

    /** Loads the model in {@code dir}, to run on {@code threads} cores. */
    public static LocalEmbeddingModel load(Path dir, int threads) throws IOException {
        long began = System.nanoTime();
        try {
            OrtEnvironment env = OrtEnvironment.getEnvironment();
            OrtSession.SessionOptions options = new OrtSession.SessionOptions();
            options.setIntraOpNumThreads(Math.max(1, threads));
            OrtSession session = env.createSession(dir.resolve(MODEL_FILE).toString(), options);
            // Whole texts as tokens: the windows are cut here, so nothing is truncated or padded by the tokenizer.
            HuggingFaceTokenizer tokenizer = HuggingFaceTokenizer.builder().optTokenizerPath(dir.resolve(TOKENIZER_FILE))
                    .optAddSpecialTokens(false).optTruncation(false).optPadding(false).build();
            LocalEmbeddingModel model = new LocalEmbeddingModel(env, session, tokenizer);
            log.info("built-in embedding model {} loaded from {} in {} ms ({} threads)", NAME, dir,
                    (System.nanoTime() - began) / 1_000_000, Math.max(1, threads));
            return model;
        } catch (OrtException e) {
            throw new IOException("cannot load the embedding model in " + dir + ": " + e.getMessage(), e);
        }
    }

    /** One unit-length vector per text, in order. {@code asQuery}: the texts are searches, not what is searched. */
    public synchronized List<float[]> embed(List<String> texts, boolean asQuery) {
        List<float[]> out = new ArrayList<>(texts.size());
        for (String text : texts) {
            List<float[]> windows = new ArrayList<>();
            for (long[] ids : TokenWindows.of(asQuery ? query : passage, tokens(text == null ? "" : text),
                    MAX_TOKENS, START, END)) {
                windows.add(run(ids));
            }
            out.add(TokenWindows.mean(windows));
        }
        return out;
    }

    private long[] tokens(String text) {
        return tokenizer.encode(text, false, false).getIds();
    }

    /** The mean of the tokens' last hidden states, at unit length: how this model's sentence vector is made. */
    private float[] run(long[] ids) {
        long[] shape = {1, ids.length};
        long[] ones = new long[ids.length];
        Arrays.fill(ones, 1);
        Map<String, OnnxTensor> inputs = new HashMap<>();
        try {
            inputs.put("input_ids", OnnxTensor.createTensor(env, LongBuffer.wrap(ids), shape));
            inputs.put("attention_mask", OnnxTensor.createTensor(env, LongBuffer.wrap(ones), shape));
            if (tokenTypes) {
                inputs.put("token_type_ids", OnnxTensor.createTensor(env, LongBuffer.wrap(new long[ids.length]), shape));
            }
            try (OrtSession.Result result = session.run(inputs)) {
                float[][] hidden = ((float[][][]) result.get(0).getValue())[0];
                float[] sum = new float[hidden[0].length];
                for (float[] token : hidden) {
                    for (int i = 0; i < sum.length; i++) {
                        sum[i] += token[i];
                    }
                }
                return TokenWindows.unit(sum);
            }
        } catch (OrtException e) {
            throw new IllegalStateException("the embedding model failed: " + e.getMessage(), e);
        } finally {
            inputs.values().forEach(OnnxTensor::close);
        }
    }

    @Override
    public synchronized void close() {
        try {
            session.close();
        } catch (OrtException e) {
            log.warn("closing the embedding model: {}", e.getMessage());
        }
        tokenizer.close();
    }
}

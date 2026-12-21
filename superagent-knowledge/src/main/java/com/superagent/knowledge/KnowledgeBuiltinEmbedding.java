package com.superagent.knowledge;

import com.superagent.embedding.LocalEmbeddingModel;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * The embedding model that comes with the program, for an installation with neither an embedding service of its own
 * nor a key in the pool: one machine is then enough for vector search. It is the same for every company (a file of the
 * installation, like the CLIs), loaded on first use and never when something else serves the vectors; it costs
 * nobody anything. Missing files or a platform it can't run on just leave it off: search stays by text.
 */
@Component
public class KnowledgeBuiltinEmbedding {

    /** What its vectors are stored under: never mixed with another model's. */
    public static final String MODEL = "builtin:" + LocalEmbeddingModel.NAME;

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBuiltinEmbedding.class);

    private final boolean enabled;
    private final Path dir;
    private final int threads;
    /** Where the tokenizer unpacks its native library: the installation's data, not the home of whoever runs it. */
    private final String nativeDir;
    private LocalEmbeddingModel model;
    private boolean broken;

    KnowledgeBuiltinEmbedding(boolean enabled, String dir, int threads) {
        this(enabled, dir, threads, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public KnowledgeBuiltinEmbedding(
            @Value("${superagent.knowledge.builtin-embedding.enabled:true}") boolean enabled,
            @Value("${superagent.knowledge.builtin-embedding.dir:./libs/embedding/multilingual-e5-small}") String dir,
            @Value("${superagent.knowledge.builtin-embedding.threads:2}") int threads,
            @Value("${superagent.knowledge.builtin-embedding.native-dir:./data/embedding-native}") String nativeDir) {
        this.nativeDir = nativeDir;
        this.enabled = enabled;
        this.dir = Path.of(dir);
        this.threads = threads;
    }

    /** Whether it can serve vectors: switched on, its files are there, and it hasn't failed to load. */
    public synchronized boolean available() {
        return enabled && !broken && (model != null || LocalEmbeddingModel.present(dir));
    }

    /** One vector per text; {@code asQuery}: the texts are what someone searches with. */
    public List<float[]> embed(List<String> texts, boolean asQuery) {
        return loaded().embed(texts, asQuery);
    }

    private synchronized LocalEmbeddingModel loaded() {
        if (!available()) {
            throw new IllegalStateException("内置向量模型不可用");
        }
        if (model == null) {
            try {
                if (nativeDir != null && !nativeDir.isBlank() && System.getProperty("DJL_CACHE_DIR") == null) {
                    System.setProperty("DJL_CACHE_DIR", Path.of(nativeDir).toAbsolutePath().toString());
                }
                model = LocalEmbeddingModel.load(dir, threads);
            } catch (IOException | RuntimeException | LinkageError e) {
                // Not retried on every search: a platform the runtime has no build for fails the same way each time.
                broken = true;
                log.warn("the built-in embedding model stays off, search goes on by text: {}", e.toString());
                throw new IllegalStateException("内置向量模型加载失败：" + e.getMessage(), e);
            }
        }
        return model;
    }

    @PreDestroy
    synchronized void close() {
        if (model != null) {
            model.close();
            model = null;
        }
    }
}

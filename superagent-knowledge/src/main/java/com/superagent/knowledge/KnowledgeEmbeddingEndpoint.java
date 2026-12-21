package com.superagent.knowledge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.superagent.core.net.EgressGuard;
import com.superagent.core.security.SecretCipher;
import com.superagent.core.settings.SystemSettingStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Optional;

/**
 * An embedding service of the company's own choosing, apart from the API key pool: an OpenAI-compatible address, a
 * model and an optional key, saved per company. It is how a company whose work all runs on its employees' computers
 * (no key in the pool) still gets vectors: from a provider it pays for this alone, or from a model it runs itself.
 * Saved, it is used in place of the pool; not saved, nothing changes.
 */
@Component
public class KnowledgeEmbeddingEndpoint {

    /** The system setting holding the JSON configuration; one per company. */
    static final String SETTING = "knowledge.embedding.endpoint";

    private static final Logger log = LoggerFactory.getLogger(KnowledgeEmbeddingEndpoint.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    /**
     * A self-hosted model sits on a private or loopback address, so those pass, as they do for the key pool's
     * endpoints; link-local and cloud metadata addresses stay refused.
     */
    private static final EgressGuard EGRESS = EgressGuard.ANY;

    /** What the page may see: never the key. */
    public record Config(String url, String model) {
    }

    private final SystemSettingStore settings;
    private final SecretCipher cipher;

    public KnowledgeEmbeddingEndpoint(SystemSettingStore settings, SecretCipher cipher) {
        this.settings = settings;
        this.cipher = cipher;
    }

    public Optional<Config> config() {
        JsonNode node = raw();
        if (node == null) {
            return Optional.empty();
        }
        String url = node.path("url").asText("");
        String model = node.path("model").asText("");
        if (url.isBlank() || model.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new Config(url.strip(), model.strip()));
    }

    /** Saves the service. A blank key keeps the saved one; a blank url or model clears it (back to the key pool). */
    public void save(String url, String model, String key) {
        if (url == null || url.isBlank() || model == null || model.isBlank()) {
            settings.put(SETTING, null);
            return;
        }
        String nextUrl = stripSlash(url);
        EGRESS.check(nextUrl);
        boolean moved = !nextUrl.equals(savedUrl());
        // The key goes wherever the address points: a new address needs the key typed again, or anyone who can edit
        // the setting could point it at their own server and collect the stored key.
        String savedKey = key != null && !key.isBlank() ? cipher.encrypt(key.strip()) : moved ? null : savedKey();
        ObjectNode out = JSON.createObjectNode().put("url", nextUrl).put("model", model.strip())
                .put("key", savedKey == null ? "" : savedKey);
        settings.put(SETTING, out.toString());
    }

    /** Where an embedding call goes: {@code {url}/embeddings}, checked again in case the name now resolves elsewhere. */
    URI embeddingsUri(Config config) {
        return URI.create(EGRESS.check(stripSlash(config.url())).toString() + "/embeddings");
    }

    /** The saved key; null when none is saved (a self-hosted model usually needs none) or it can't be read. */
    String key() {
        String stored = savedKey();
        if (stored == null) {
            return null;
        }
        try {
            return cipher.decrypt(stored);
        } catch (RuntimeException e) {
            log.warn("the saved embedding key cannot be decrypted, sending without it: {}", e.getMessage());
            return null;
        }
    }

    private JsonNode raw() {
        String stored = settings.all().get(SETTING);
        if (stored == null || stored.isBlank()) {
            return null;
        }
        try {
            return JSON.readTree(stored);
        } catch (Exception e) {
            log.warn("knowledge embedding endpoint setting is not valid JSON, it is ignored: {}", e.getMessage());
            return null;
        }
    }

    private String savedUrl() {
        JsonNode node = raw();
        return node == null ? "" : stripSlash(node.path("url").asText(""));
    }

    private String savedKey() {
        JsonNode node = raw();
        String stored = node == null ? "" : node.path("key").asText("");
        return stored.isBlank() ? null : stored;
    }

    private static String stripSlash(String url) {
        String clean = url.strip();
        return clean.endsWith("/") ? clean.substring(0, clean.length() - 1) : clean;
    }
}

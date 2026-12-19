package com.annosoft.server.knowledge;

import com.annosoft.rag.KnowledgeIngestService;
import com.annosoft.rag.config.AnnoRagProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.AbstractEmbeddingModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnowledgeIngestServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void deleteRemovesMatchingChunksWithoutCallingEmbeddingModel() throws Exception {
        Path storeFile = tempDir.resolve("vector-store.json");
        Files.writeString(storeFile, """
                {
                  "chunk-a": {
                    "id": "chunk-a",
                    "text": "alpha",
                    "metadata": {
                      "docId": "doc-a",
                      "source": "a.md"
                    },
                    "embedding": [1.0, 0.0]
                  },
                  "chunk-b": {
                    "id": "chunk-b",
                    "text": "beta",
                    "metadata": {
                      "docId": "doc-b",
                      "source": "b.md"
                    },
                    "embedding": [0.0, 1.0]
                  }
                }
                """);

        EmbeddingModel failingEmbedding = new AbstractEmbeddingModel() {
            @Override
            public float[] embed(Document document) {
                throw new AssertionError("delete must not invoke embeddingModel.embed(Document)");
            }

            @Override
            public EmbeddingResponse call(EmbeddingRequest request) {
                throw new AssertionError("delete must not invoke embeddingModel.call(EmbeddingRequest)");
            }
        };

        SimpleVectorStore store = SimpleVectorStore.builder(failingEmbedding).build();
        store.load(storeFile.toFile());

        AnnoRagProperties props = new AnnoRagProperties(true, storeFile.toString(), 5, 0.5, 800);
        KnowledgeIngestService service = new KnowledgeIngestService(store, props);

        service.delete("doc-a");

        String saved = Files.readString(storeFile);
        assertFalse(saved.contains("chunk-a"));
        assertFalse(saved.contains("doc-a"));
        assertTrue(saved.contains("chunk-b"));
        assertTrue(saved.contains("doc-b"));
    }
}

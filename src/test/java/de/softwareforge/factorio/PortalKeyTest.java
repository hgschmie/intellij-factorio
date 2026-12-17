package de.softwareforge.factorio;

import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.credentialStore.CredentialStore;
import com.intellij.credentialStore.Credentials;
import com.intellij.openapi.progress.ProcessCanceledException;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

class PortalKeyTest {
    private final CredentialAttributes account = new CredentialAttributes("Softwareforge Factorio Mod Portal");
    private final CredentialStore store = new CredentialStore() {
        private Credentials saved;
        @Override public Credentials get(CredentialAttributes attributes) {
            assertEquals(account, attributes);
            return saved;
        }
        @Override public void set(CredentialAttributes attributes, Credentials value) {
            assertEquals(account, attributes);
            saved = value;
        }
    };

    @Test void rejectedFirstKeyIsNeverStored() {
        assertThrows(IOException.class, () -> PortalKey.run(store, false, () -> "invalid", key -> {
            assertNull(store.getPassword(account));
            throw new IOException("Rejected by test portal");
        }));
        assertNull(store.getPassword(account));
    }

    @Test void replacesOnlyAfterSuccessAndReusesTheReplacement() throws Exception {
        store.setPassword(account, "old");
        assertThrows(IOException.class, () -> PortalKey.run(store, true, () -> "wrong", key -> {
            throw new IOException("Upload failed");
        }));
        assertEquals("old", store.getPassword(account));
        assertTrue(PortalKey.run(store, true, () -> "  replacement  ", key -> {
            assertEquals("replacement", key);
            assertEquals("old", store.getPassword(account));
        }));
        assertTrue(PortalKey.run(store, false, () -> fail("Unexpected password prompt"),
            key -> assertEquals("replacement", key)));
        PortalKey.forget(store);
        assertNull(store.get(account));
    }

    @Test void cancelledAndEmptyPromptsNeverRunTheCommand() {
        store.setPassword(account, "original");
        assertThrows(ProcessCanceledException.class, () -> PortalKey.run(store, true, () -> null, key -> fail()));
        assertThrows(IllegalArgumentException.class, () -> PortalKey.run(store, true, () -> "   ", key -> fail()));
        assertEquals("original", store.getPassword(account));
    }

    @Test void anotherProjectCanForgetAKeyDuringAnUpload() throws Exception {
        store.setPassword(account, "original");
        assertFalse(PortalKey.run(store, true, () -> "replacement", key -> PortalKey.forget(store)));
        assertNull(store.getPassword(account));
    }
}

package de.softwareforge.factorio;

import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.credentialStore.CredentialStore;
import com.intellij.openapi.progress.ProcessCanceledException;
import java.util.Objects;
import java.util.function.Supplier;

/** Manages the single Mod Portal key shared by all projects in this IDE. */
final class PortalKey {
    private static final CredentialAttributes ACCOUNT = new CredentialAttributes("Softwareforge Factorio Mod Portal");

    private PortalKey() {}

    interface Command {
        void run(String key) throws Exception;
    }

    /** Returns false if the command succeeded but the new key could not be saved. */
    static boolean run(CredentialStore store, boolean replace, Supplier<String> prompt, Command command) throws Exception {
        String previous = store.getPassword(ACCOUNT);
        if (!replace && previous != null && !previous.isBlank()) {
            command.run(previous.strip());
            return true;
        }
        String entered = prompt.get();
        if (entered == null) throw new ProcessCanceledException();
        String key = entered.strip();
        if (key.isEmpty()) throw new IllegalArgumentException("Enter a Mod Portal API key.");
        command.run(key);

        // Another project may have replaced or forgotten the key during the upload.
        synchronized (ACCOUNT) {
            try {
                if (!Objects.equals(previous, store.getPassword(ACCOUNT))) return false;
                store.setPassword(ACCOUNT, key);
                return true;
            } catch (ProcessCanceledException cancelled) {
                throw cancelled;
            } catch (RuntimeException unavailable) {
                // A Password Safe failure must not invite a retry of a completed upload.
                return false;
            }
        }
    }

    static void forget(CredentialStore store) {
        synchronized (ACCOUNT) {
            store.setPassword(ACCOUNT, null);
        }
    }
}

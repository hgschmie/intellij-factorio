package de.softwareforge.factorio;

import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.redhat.devtools.lsp4ij.LSPIJEditorUtils;
import static de.softwareforge.factorio.FactorioLocaleFileTypeTest.createFile;

public class FactorioChangelogFileTypeTest extends HeavyPlatformTestCase {
    public void testChangelogIsFirstClassOnlyAtModRoot() throws Exception {
        FactorioSettings.get(getProject()).serviceMode = "DISABLED";
        var types = FileTypeManager.getInstance();
        assertSame(PlainTextFileType.INSTANCE, types.getFileTypeByFileName("changelog.txt"));
        assertSame(PlainTextFileType.INSTANCE, types.getFileTypeByFileName("notes.txt"));
        var root = Toolkit.root(getProject());
        String text = "Version: 0.1.0\n  Features:\n    - Initial release.\n";
        var file = createFile(root.resolve("changelog.txt"), text);
        assertSame(PlainTextFileType.INSTANCE, file.getFileType());
        createFile(root.resolve("info.json"), "{\"name\":\"test\",\"version\":\"0.1.0\",\"factorio_version\":\"2.1\"}");
        FactorioModules.get(getProject()).refresh();
        com.intellij.testFramework.PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertSame(FactorioChangelogFileType.INSTANCE, file.getFileType());
        createFile(root.resolve("docs/info.json"), "{}");
        assertSame(PlainTextFileType.INSTANCE, createFile(root.resolve("docs/changelog.txt"), text).getFileType());
        var psi = PsiManager.getInstance(getProject()).findFile(file);
        assertNotNull(psi);
        assertEquals(text, psi.getText());
        // Test the actual suggestion eligibility checks: the notification provider
        // itself unconditionally returns null in IDE unit-test mode.
        assertFalse(LSPIJEditorUtils.isPlainTextFile(psi));
        assertFalse(LSPIJEditorUtils.isAbstractFileTypeFile(psi));
        assertFalse(LSPIJEditorUtils.isTextMateFile(psi));
        java.nio.file.Files.delete(root.resolve("info.json"));
        FactorioModules.get(getProject()).refresh();
        com.intellij.testFramework.PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertSame(PlainTextFileType.INSTANCE, file.getFileType());
    }
}

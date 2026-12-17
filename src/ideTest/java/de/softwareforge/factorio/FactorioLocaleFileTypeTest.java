package de.softwareforge.factorio;

import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.FileTypeEvent;
import com.intellij.openapi.fileTypes.FileTypeListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import java.nio.file.Files;
import java.nio.file.Path;

public class FactorioLocaleFileTypeTest extends HeavyPlatformTestCase {
    static VirtualFile createFile(Path path, String text) throws Exception {
        Files.createDirectories(path.getParent());
        Files.writeString(path, text);
        var file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path);
        assertNotNull(file);
        return file;
    }

    public void testOnlyModLocalesAreRecognizedAndCanBeOpenedAsText() throws Exception {
        FactorioSettings.get(getProject()).serviceMode="DISABLED";
        var type = FactorioLocaleFileType.INSTANCE;
        assertNotSame(type, FileTypeManager.getInstance().getFileTypeByFileName("messages.cfg"));
        Path root = Toolkit.root(getProject());
        var nested = createFile(root.resolve("other/locale/en/test.cfg"), "key=value");
        assertNotSame(type, nested.getFileType());
        var changes = new java.util.concurrent.atomic.AtomicInteger();
        ApplicationManager.getApplication().getMessageBus().connect(getTestRootDisposable())
            .subscribe(FileTypeManager.TOPIC, new FileTypeListener() {
                @Override public void fileTypesChanged(FileTypeEvent event) { changes.incrementAndGet(); }
            });
        createFile(root.resolve("info.json"), "{\"name\":\"test\",\"version\":\"0.1.0\",\"factorio_version\":\"2.1\"}");
        FactorioModules.get(getProject()).refresh();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertSame(type, nested.getFileType());
        for (String name : new String[]{"messages.cfg", "locale/test.cfg", "locale/en/nested/test.cfg",
                "other/locale/en/nested/test.cfg", "config-path.cfg"}) {
            assertNotSame(name, type, createFile(root.resolve(name), "setting=true").getFileType());
        }
        assertSame(FactorioIcons.FACTORIO,type.getIcon());
        assertFalse(type.isBinary());
        var file=createFile(root.resolve("locale/en/messages.cfg"),"[entity-name]\nlocomotive=Locomotive\n");
        assertSame(type,file.getFileType());
        var document=FileDocumentManager.getInstance().getDocument(file);
        assertNotNull(document);
        assertEquals("[entity-name]\nlocomotive=Locomotive\n",document.getText());
        assertNotSame(type,FileTypeManager.getInstance().getFileTypeByFileName("control.lua"));
        Files.delete(root.resolve("info.json"));
        FactorioModules.get(getProject()).refresh();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertNotSame(type, nested.getFileType());
        assertEquals("Mod discovery and removal should not broadcast IDE-wide file type changes", 0, changes.get());
    }
    public void testLocaleHighlightingAndIncrementalRestart() {
        var highlighter = com.intellij.openapi.fileTypes.SyntaxHighlighterFactory.getSyntaxHighlighter(
            FactorioLocaleFileType.INSTANCE, getProject(), null);
        assertInstanceOf(highlighter, FactorioLocaleHighlighter.class);
        String text = "  # comment\r\n[entity-name]\r\nname=Hello __1__ __CONTROL__open-gui__ [color=green]world[/color]\\n😀\n"
            + "; another comment\n[unfinished\nnext=value=with;literal#characters\nempty=\n";
        var lexer = highlighter.getHighlightingLexer();
        lexer.start(text);
        var types = new java.util.HashSet<com.intellij.psi.tree.IElementType>();
        int end = 0;
        while (lexer.getTokenType() != null) {
            assertEquals(end, lexer.getTokenStart());
            assertTrue(lexer.getTokenEnd() > end);
            types.add(lexer.getTokenType());
            // Editor highlighting restarts from a saved token boundary after an edit.
            var restarted = highlighter.getHighlightingLexer();
            restarted.start(text, lexer.getTokenStart(), text.length(), lexer.getState());
            assertSame(lexer.getTokenType(), restarted.getTokenType());
            assertEquals(lexer.getTokenEnd(), restarted.getTokenEnd());
            if (lexer.getTokenType() != com.intellij.psi.TokenType.WHITE_SPACE)
                assertEquals(1, highlighter.getTokenHighlights(lexer.getTokenType()).length);
            end = lexer.getTokenEnd();
            lexer.advance();
        }
        assertEquals(text.length(), end);
        assertTrue(types.containsAll(java.util.List.of(FactorioLocaleHighlighter.SECTION,
            FactorioLocaleHighlighter.PROPERTY, FactorioLocaleHighlighter.COMMENT,
            FactorioLocaleHighlighter.SEPARATOR, FactorioLocaleHighlighter.PARAMETER,
            FactorioLocaleHighlighter.MARKUP, FactorioLocaleHighlighter.ESCAPE)));
        lexer.start("name=__1__\nnext=value");
        assertSame(FactorioLocaleHighlighter.PROPERTY, lexer.getTokenType());
        lexer.advance(); assertSame(FactorioLocaleHighlighter.SEPARATOR, lexer.getTokenType());
        lexer.advance(); assertSame(FactorioLocaleHighlighter.PARAMETER, lexer.getTokenType());
        lexer.advance(); lexer.advance(); assertSame(FactorioLocaleHighlighter.PROPERTY, lexer.getTokenType());
        for (String placeholder : java.util.List.of("__1__", "__CONTROL_KEY_SHIFT__", "__CONTROL__open-gui__", "__plural_for_parameter__1__")) {
            lexer.start("key=" + placeholder);
            lexer.advance(); lexer.advance();
            assertSame(FactorioLocaleHighlighter.PARAMETER, lexer.getTokenType());
            assertEquals(4 + placeholder.length(), lexer.getTokenEnd());
        }
        assertEquals(8, new FactorioLocaleHighlighter.Colors().getAttributeDescriptors().length);
    }
}

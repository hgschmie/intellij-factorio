package de.softwareforge.factorio;

import com.intellij.analysis.problemsView.toolWindow.ProblemsView;
import com.intellij.analysis.problemsView.toolWindow.ProblemsViewPanelProvider;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.RegisterToolWindowTask;
import com.intellij.openapi.wm.ToolWindowId;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.ComponentUtil;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleColoredComponent;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.FileContentUtilCore;
import com.intellij.util.ui.UIUtil;
import com.redhat.devtools.lsp4ij.client.features.LSPDiagnosticFeature;
import org.eclipse.lsp4j.*;
import java.awt.BorderLayout;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;
import javax.swing.tree.*;

public class FactorioProblemsTest extends HeavyPlatformTestCase {
    private Path root;
    @Override protected void setUp() throws Exception {
        super.setUp();
        root=Files.createTempDirectory(Files.createDirectories(Path.of(System.getProperty("factorio.test.work"))),"problems-");
        FactorioSettings.get(getProject()).serviceMode="DISABLED";
    }
    private VirtualFile file(String relative) throws Exception {
        Path path=root.resolve(relative);Files.createDirectories(path.getParent());Files.writeString(path,"-- first\n-- second\n-- third\n");
        return Objects.requireNonNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path));
    }
    private Diagnostic diagnostic(String text,DiagnosticSeverity severity) {
        var d=new Diagnostic(new Range(new Position(1,3),new Position(1,6)),text);d.setSeverity(severity);d.setCode("test");return d;
    }
    private List<FactorioProblemsModel.Problem> leaves(Tree tree) {
        var result=new ArrayList<FactorioProblemsModel.Problem>();
        var nodes=((DefaultMutableTreeNode)tree.getModel().getRoot()).depthFirstEnumeration();
        while(nodes.hasMoreElements())if(((DefaultMutableTreeNode)nodes.nextElement()).getUserObject() instanceof FactorioProblemsModel.Problem p)result.add(p);
        return result;
    }

    private ActionToolbar toolbar(FactorioProblemsPanel panel) {
        var west = ((BorderLayout) panel.getLayout()).getLayoutComponent(BorderLayout.WEST);
        var toolbar = (ActionToolbar) west;
        assertEquals(SwingConstants.VERTICAL, toolbar.getOrientation());
        return toolbar;
    }

    private AnActionEvent event(AnAction action) {
        return AnActionEvent.createEvent(action, SimpleDataContext.getProjectContext(getProject()),
            action.getTemplatePresentation().clone(), ActionPlaces.PROBLEMS_VIEW_TOOLBAR, ActionUiKind.NONE, null);
    }

    private AnAction action(ActionGroup group, String text) {
        return Arrays.stream(group.getChildren(event(group)))
            .filter(a -> text.equalsIgnoreCase(a.getTemplatePresentation().getText()))
            .findFirst().orElseThrow(() -> new AssertionError("Missing action " + text));
    }

    private void invoke(AnAction action) {
        action.actionPerformed(event(action));
    }

    private void filter(FactorioProblemsPanel panel, String text) {
        var menu = (ActionGroup) action(toolbar(panel).getActionGroup(), "Filter Problems");
        assertTrue(menu.isPopup());
        assertSame(AllIcons.Actions.GroupBy, menu.getTemplatePresentation().getIcon());
        var choice = (ToggleAction) action(menu, text);
        invoke(choice);
        assertTrue(choice.isSelected(event(choice)));
    }

    private TreePath path(Tree tree, int... indices) {
        var node = (DefaultMutableTreeNode) tree.getModel().getRoot();
        for (int index : indices) node = (DefaultMutableTreeNode) node.getChildAt(index);
        return new TreePath(node.getPath());
    }

    private String label(Tree tree, int... indices) {
        var path = path(tree, indices);
        var cell = tree.getCellRenderer().getTreeCellRendererComponent(tree, path.getLastPathComponent(),
            false, tree.isExpanded(path), false, tree.getRowForPath(path), false);
        return ((SimpleColoredComponent) cell).getCharSequence(false).toString();
    }

    public void testProblemsContentOwnsOnlyItsPanelAndShowsTheTotal() throws Exception {
        var windows = ToolWindowManager.getInstance(getProject());
        var window = windows.registerToolWindow(RegisterToolWindowTask.notClosable(ToolWindowId.PROBLEMS_VIEW));
        Disposer.register(getTestRootDisposable(), () -> windows.unregisterToolWindow(ToolWindowId.PROBLEMS_VIEW));
        new ProblemsView().createToolWindowContent(getProject(), window);
        var manager = window.getContentManager();
        var content = Arrays.stream(manager.getContents())
            .filter(tab -> tab.getComponent() instanceof FactorioProblemsPanel)
            .findFirst().orElseThrow();
        var panel = (FactorioProblemsPanel) content.getComponent();
        var other = ContentFactory.getInstance().createContent(new JPanel(), "Other", false);
        manager.addContent(other);
        assertSame(FactorioIcons.FDE, content.getIcon());
        assertEquals("Factorio", content.getDisplayName());

        var module = new FactorioProblemsModel.Module(root.resolve("mod"), "mod");
        var store = FactorioProblems.get(getProject());
        store.configure(List.of(module));
        var session = store.register(module);
        store.update(session, module, file("mod/control.lua"), List.of(diagnostic("Warning", DiagnosticSeverity.Warning)),
            new LSPDiagnosticFeature(), "EmmyLua");
        panel.refresh();
        assertEquals("Factorio (1)", content.getDisplayName());
        store.remove(session);
        panel.refresh();
        assertEquals("Factorio", content.getDisplayName());
        assertEquals("Other", other.getDisplayName());
        assertTrue(manager.removeContent(content, true));
        assertTrue(Disposer.isDisposed(panel));
    }

    public void testRegisteredTabCombinesModulesAndFiltersAndNavigates() throws Exception {
        assertTrue(ProblemsViewPanelProvider.getEP().getExtensionList(getProject()).stream().anyMatch(p->p instanceof FactorioProblemsPanel.Provider));
        var a=new FactorioProblemsModel.Module(root.resolve("alpha"),"alpha");
        var b=new FactorioProblemsModel.Module(root.resolve("beta"),"beta");
        var store=FactorioProblems.get(getProject());store.configure(List.of(a,b));
        var lua=store.register(a);var locale=store.register(a);var other=store.register(b);
        var af=file("alpha/control.lua");var bf=file("beta/changelog.txt");
        var feature=new LSPDiagnosticFeature();
        store.update(lua,a,af,List.of(diagnostic("Lua warning",DiagnosticSeverity.Warning)),feature,"EmmyLua");
        store.update(locale,a,af,List.of(diagnostic("Locale error",DiagnosticSeverity.Error)),feature,"factorio-locale");
        store.update(other,b,bf,List.of(diagnostic("Changelog error",DiagnosticSeverity.Error)),feature,"factorio-changelog");
        var panel=new FactorioProblemsPanel(getProject());
        try {
            // The native expand and collapse actions check whether their target is showing.
            ComponentUtil.markAsShowing(panel, true);
            assertEquals("Factorio",panel.getName(0));
            var tree=Objects.requireNonNull(UIUtil.findComponentOfType(panel,Tree.class));
            assertEquals(3,leaves(tree).size());
            assertTrue(UIUtil.findComponentsOfType(panel, JComboBox.class).isEmpty());
            filter(panel, "alpha");
            assertEquals(2, leaves(tree).size());
            filter(panel, "Warnings");
            assertEquals("Lua warning", leaves(tree).get(0).message());
            filter(panel, "All severities");
            var search=Objects.requireNonNull(UIUtil.findComponentOfType(panel,SearchTextField.class));search.setText("Locale");
            assertEquals(1,leaves(tree).size());
            var node=(DefaultMutableTreeNode)((DefaultMutableTreeNode)((DefaultMutableTreeNode)tree.getModel().getRoot()).getChildAt(0)).getChildAt(0);
            tree.setSelectionPath(new TreePath(((DefaultMutableTreeNode)node.getChildAt(0)).getPath()));
            tree.getActionMap().get("factorio.jump").actionPerformed(new java.awt.event.ActionEvent(tree,0,""));
            var editor=com.intellij.openapi.fileEditor.FileEditorManager.getInstance(getProject()).getSelectedTextEditor();
            assertNotNull(editor);assertEquals(1,editor.getCaretModel().getLogicalPosition().line);assertEquals(3,editor.getCaretModel().getLogicalPosition().column);
            search.setText("");filter(panel, "All modules");
            // A new panel/view uses existing results rather than opening each source file.
            store.remove(lua);panel.refresh();assertEquals(2,leaves(tree).size());
            store.update(lua,a,af,List.of(diagnostic("late",DiagnosticSeverity.Error)),feature,"EmmyLua");panel.refresh();assertEquals(2,leaves(tree).size());
            store.configure(List.of(b));panel.refresh();assertEquals(1,leaves(tree).size());
            assertEquals("beta",leaves(tree).get(0).module().name());
            // Render both services/modules expanded for a representative preview.
            store.configure(List.of(a,b));
            lua=store.register(a);locale=store.register(a);
            store.update(lua,a,af,List.of(diagnostic("Undefined field: storage.trains",DiagnosticSeverity.Warning)),feature,"EmmyLua");
            store.update(locale,a,af,List.of(diagnostic("Unknown locale key: locomotive.name",DiagnosticSeverity.Error)),feature,"factorio-locale");
            panel.refresh();
            invoke(action(toolbar(panel).getActionGroup(), "Expand All"));
            assertTrue(tree.getRowCount()>3);
            preview(panel, "factorio-problems.png");
        } finally { Disposer.dispose(panel); }
    }
    public void testReparseKeepsProblemsButRenameClearsThem() throws Exception {
        var module = new FactorioProblemsModel.Module(root.resolve("mod"), "mod");
        var store = FactorioProblems.get(getProject());
        store.configure(List.of(module));
        var file = file("mod/locale/en/test.cfg");
        var editors = FileEditorManager.getInstance(getProject());
        editors.openFile(file, true);
        try {
            store.update(store.register(module), module, file, List.of(diagnostic("Duplicate key", DiagnosticSeverity.Error)),
                new LSPDiagnosticFeature(), "factorio-locale");
            assertEquals(1, store.snapshot().problems().size());
            FileContentUtilCore.reparseFiles(file);
            assertEquals(1, store.snapshot().problems().size());
            WriteAction.run(() -> file.rename(this, "renamed.cfg"));
            assertTrue(store.snapshot().problems().isEmpty());
        } finally {
            editors.closeFile(file);
        }
    }

    public void testAllSeverityCountsAndFilters() throws Exception {
        var module=new FactorioProblemsModel.Module(root.resolve("mod"),"mod");
        var store=FactorioProblems.get(getProject());store.configure(List.of(module));
        var owner=store.register(module);var file=file("mod/control.lua");
        store.update(owner,module,file,List.of(
            diagnostic("error",DiagnosticSeverity.Error),diagnostic("warning",DiagnosticSeverity.Warning),
            diagnostic("information",DiagnosticSeverity.Information),diagnostic("hint",DiagnosticSeverity.Hint)),new LSPDiagnosticFeature(),"EmmyLua");
        var panel=new FactorioProblemsPanel(getProject());
        try {
            var tree=Objects.requireNonNull(UIUtil.findComponentOfType(panel,Tree.class));
            assertEquals(4,leaves(tree).size());
            assertTrue(UIUtil.findComponentsOfType(panel,JLabel.class).stream().anyMatch(label->
                "4 problems · 1 error · 1 warning · 1 information · 1 hint".equals(label.getText())));
            filter(panel, "Hints");
            assertEquals(1, leaves(tree).size());
            assertEquals("hint", leaves(tree).get(0).message());
            filter(panel, "Information");
            assertEquals(1, leaves(tree).size());
            assertEquals("information", leaves(tree).get(0).message());
            filter(panel, "Errors and warnings");
            assertEquals(2, leaves(tree).size());
        } finally { Disposer.dispose(panel); }
    }

    public void testCollapsedFoldersCountFilteredDiagnosticsWithinEachModule() throws Exception {
        var alpha = new FactorioProblemsModel.Module(root.resolve("alpha"), "alpha");
        var beta = new FactorioProblemsModel.Module(root.resolve("beta"), "beta");
        var store = FactorioProblems.get(getProject());
        store.configure(List.of(alpha, beta));
        var owner = store.register(alpha);
        var feature = new LSPDiagnosticFeature();
        var nested = file("alpha/scripts/ui/main.lua");
        var warning = diagnostic("Unused variable", DiagnosticSeverity.Warning);
        var error = diagnostic("Undefined field", DiagnosticSeverity.Error);
        store.update(owner, alpha, nested, List.of(error, warning), feature, "EmmyLua");
        store.update(owner, alpha, file("alpha/scripts/events.lua"), List.of(warning), feature, "EmmyLua");
        store.update(owner, alpha, file("alpha/control.lua"), List.of(error), feature, "EmmyLua");
        store.update(store.register(beta), beta, file("beta/scripts/ui/main.lua"), List.of(error), feature, "EmmyLua");

        var panel = new FactorioProblemsPanel(getProject());
        try {
            ComponentUtil.markAsShowing(panel, true);
            var tree = Objects.requireNonNull(UIUtil.findComponentOfType(panel, Tree.class));
            var actions = toolbar(panel).getActionGroup();
            var toggle = (ToggleAction) action(actions, "Show Directory Tree");
            assertFalse(toggle.isSelected(event(toggle)));
            assertEquals(Path.of("scripts", "ui", "main.lua") + " (2)", label(tree, 0, 2));
            invoke(toggle);
            assertTrue(toggle.isSelected(event(toggle)));
            assertFalse(tree.isExpanded(path(tree, 0, 0)));
            assertEquals("scripts (3)", label(tree, 0, 0));
            assertEquals("control.lua (1)", label(tree, 0, 1));
            assertEquals("scripts (1)", label(tree, 1, 0));
            tree.expandPath(path(tree, 0, 0));
            assertFalse(tree.isExpanded(path(tree, 0, 0, 0)));
            assertEquals("ui (2)", label(tree, 0, 0, 0));
            assertEquals("events.lua (1)", label(tree, 0, 0, 1));
            if (!java.awt.GraphicsEnvironment.isHeadless()) preview(panel, "factorio-problems-tree.png");

            filter(panel, "Warnings");
            assertEquals("scripts (2)", label(tree, 0, 0));
            assertEquals("ui (1)", label(tree, 0, 0, 0));
            assertEquals(2, leaves(tree).size());
            var search = Objects.requireNonNull(UIUtil.findComponentOfType(panel, SearchTextField.class));
            search.setText("main.lua");
            assertEquals("scripts (1)", label(tree, 0, 0));
            assertEquals(1, leaves(tree).size());
            search.setText("");
            filter(panel, "All severities");
            store.update(owner, alpha, nested, List.of(warning), feature, "EmmyLua");
            panel.refresh();
            assertTrue(tree.isExpanded(path(tree, 0, 0)));
            assertFalse(tree.isExpanded(path(tree, 0, 0, 0)));
            assertEquals("scripts (2)", label(tree, 0, 0));
            assertEquals("ui (1)", label(tree, 0, 0, 0));

            invoke(action(actions, "Collapse All"));
            assertEquals(2, tree.getRowCount());
            assertTrue(label(tree, 0).startsWith("alpha  3 problems"));
            invoke(action(actions, "Expand All"));
            assertTrue(tree.isExpanded(path(tree, 0, 0, 0, 0)));
            filter(panel, "alpha");
            store.configure(List.of(beta));
            panel.refresh();
            assertEquals(List.of(beta), leaves(tree).stream().map(FactorioProblemsModel.Problem::module).toList());
        } finally { Disposer.dispose(panel); }
    }

    public void testModuleFilterFollowsRootWhenTheModuleIsRenamed() throws Exception {
        var mod = new FactorioProblemsModel.Module(root.resolve("mod"), "before");
        var other = new FactorioProblemsModel.Module(root.resolve("other"), "other");
        var store = FactorioProblems.get(getProject());
        store.configure(List.of(mod, other));
        var feature = new LSPDiagnosticFeature();
        var source = file("mod/control.lua");
        var foreign = file("other/scripts/ui/main.lua");
        var errors = List.of(diagnostic("Undefined field", DiagnosticSeverity.Error));
        store.update(store.register(mod), mod, source, errors, feature, "EmmyLua");
        store.update(store.register(other), other, foreign, errors, feature, "EmmyLua");
        var panel = new FactorioProblemsPanel(getProject());
        try {
            var tree = Objects.requireNonNull(UIUtil.findComponentOfType(panel, Tree.class));
            filter(panel, "before");
            assertEquals(1, leaves(tree).size());
            var renamed = new FactorioProblemsModel.Module(mod.root(), "renamed_mod");
            store.configure(List.of(renamed, other));
            panel.refresh();
            assertTrue(leaves(tree).isEmpty());
            var session = store.register(renamed);
            store.update(session, renamed, foreign, errors, feature, "EmmyLua");
            store.update(session, renamed, source, errors, feature, "EmmyLua");
            panel.refresh();
            assertEquals(1, leaves(tree).size());
            assertEquals(renamed, leaves(tree).getFirst().module());
            filter(panel, "All modules");
            assertEquals(2, leaves(tree).size());
            filter(panel, "renamed_mod");
            invoke(action(toolbar(panel).getActionGroup(), "Show Directory Tree"));
            assertEquals(1, leaves(tree).size());
            assertEquals("control.lua (1)", label(tree, 0, 0));
        } finally { Disposer.dispose(panel); }
    }

    public void testLayoutSwitchPreservesSelectedDiagnosticAndRemembersProjectChoice() throws Exception {
        var module = new FactorioProblemsModel.Module(root.resolve("mod"), "mod");
        var store = FactorioProblems.get(getProject());
        store.configure(List.of(module));
        var source = file("mod/scripts/ui/main.lua");
        store.update(store.register(module), module, source, List.of(diagnostic("Unused", DiagnosticSeverity.Warning)),
            new LSPDiagnosticFeature(), "EmmyLua");

        var panel = new FactorioProblemsPanel(getProject());
        try {
            var tree = Objects.requireNonNull(UIUtil.findComponentOfType(panel, Tree.class));
            var toggle = action(toolbar(panel).getActionGroup(), "Show Directory Tree");
            tree.setSelectionPath(path(tree, 0, 0, 0));
            invoke(toggle);
            assertEquals("main.lua (1)", label(tree, 0, 0, 0, 0));
            assertEquals(path(tree, 0, 0, 0, 0, 0), tree.getSelectionPath());
            assertTrue(tree.isVisible(tree.getSelectionPath()));
            var reopened = new FactorioProblemsPanel(getProject());
            try {
                var otherTree = Objects.requireNonNull(UIUtil.findComponentOfType(reopened, Tree.class));
                assertEquals("scripts (1)", label(otherTree, 0, 0));
            } finally { Disposer.dispose(reopened); }
            invoke(toggle);
            assertEquals(path(tree, 0, 0, 0), tree.getSelectionPath());
            assertEquals(Path.of("scripts", "ui", "main.lua") + " (1)", label(tree, 0, 0));
        } finally { Disposer.dispose(panel); }
    }

    private void preview(FactorioProblemsPanel panel, String filename) throws Exception {
        PlatformTestUtil.waitForFuture(toolbar(panel).updateActionsAsync());
        panel.setSize(1050, 420);
        layout(panel);
        var image = new java.awt.image.BufferedImage(1050, 420, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        panel.paint(graphics);
        graphics.dispose();
        javax.imageio.ImageIO.write(image, "png", root.resolve(filename).toFile());
    }
    private static void layout(java.awt.Container component) { component.doLayout();for(var child:component.getComponents())if(child instanceof java.awt.Container c)layout(c); }
}

package de.softwareforge.factorio;

import com.intellij.analysis.problemsView.toolWindow.ProblemsViewPanelProvider;
import com.intellij.analysis.problemsView.toolWindow.ProblemsViewTab;
import com.intellij.icons.AllIcons;
import com.intellij.ide.CommonActionsManager;
import com.intellij.ide.DefaultTreeExpander;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbAwareToggleAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.wm.ToolWindowId;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.*;
import com.intellij.ui.components.*;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentManager;
import com.intellij.ui.content.ContentManagerEvent;
import com.intellij.ui.content.ContentManagerListener;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBUI;
import org.eclipse.lsp4j.DiagnosticSeverity;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.*;
import javax.swing.tree.*;

/** Project-wide FDE diagnostics inside the existing IntelliJ Problems window. */
public final class FactorioProblemsPanel extends JPanel implements ProblemsViewTab, Disposable, UiDataProvider {
    public static final String TAB_ID="SoftwareforgeFactorioProblems";
    private static final String SHOW_TREE = TAB_ID + ".showDirectoryTree";
    private record Severity(DiagnosticSeverity type, String label) {
        int level() { return type.getValue(); }

        String count(long total) {
            String noun = total == 1 ? type.name() : label;
            return total + " " + noun.toLowerCase(Locale.ROOT);
        }
    }

    private static final List<Severity> SEVERITIES = List.of(
        new Severity(DiagnosticSeverity.Error, "Errors"), new Severity(DiagnosticSeverity.Warning, "Warnings"),
        new Severity(DiagnosticSeverity.Hint, "Hints"), new Severity(DiagnosticSeverity.Information, "Information"));
    private final Project project;
    private final FactorioProblems problems;
    private final Tree tree=new Tree(new DefaultMutableTreeNode());
    private List<FactorioProblemsModel.Module> modules = List.of();
    private final Map<Path, Boolean> modChoices = new HashMap<>();
    private boolean selectNewMods = true;
    private final Set<Integer> severities = SEVERITIES.stream().map(Severity::level).collect(Collectors.toCollection(HashSet::new));
    private boolean showTree;
    private final SearchTextField search=new SearchTextField();
    private final JBLabel summary=new JBLabel();
    private final JButton start=new JButton("Start services");
    private Content content;
    private boolean rebuilding;
    private boolean selected;
    private boolean visible=true;
    private boolean disposed;
    private record ModuleGroup(FactorioProblemsModel.Module module, String summary) {}
    private record FolderGroup(Path path, int count) {}
    private record FileGroup(Path path, String label, int count) {}

    public FactorioProblemsPanel(Project project) {
        super(new BorderLayout());
        this.project=project; problems=FactorioProblems.get(project);
        showTree = PropertiesComponent.getInstance(project).getBoolean(SHOW_TREE);
        add(createToolbar(), BorderLayout.WEST);
        start.setToolTipText("Start services for all modules and keep them running for this project session; reuse servers already running");
        start.addActionListener(e->FactorioServerManager.get(project).startServices());
        search.getTextEditor().getEmptyText().setText("Filter problems");
        search.getTextEditor().getAccessibleContext().setAccessibleName("Filter Factorio problems");
        var body = new JPanel(new BorderLayout());
        add(body, BorderLayout.CENTER);
        var header = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        header.setBorder(JBUI.Borders.empty(4, 8));
        header.add(search, BorderLayout.CENTER);
        header.add(start, BorderLayout.EAST);
        body.add(header, BorderLayout.NORTH);
        tree.setRootVisible(false); tree.setShowsRootHandles(true);
        tree.setCellRenderer(new Renderer()); tree.setRowHeight(0);
        ToolTipManager.sharedInstance().registerComponent(tree);
        body.add(new JBScrollPane(tree),BorderLayout.CENTER);
        summary.setBorder(JBUI.Borders.empty(4,8)); body.add(summary,BorderLayout.SOUTH);
        search.addDocumentListener(new com.intellij.ui.DocumentAdapter() {
            @Override protected void textChanged(javax.swing.event.DocumentEvent e) { refresh(); }
        });
        new DoubleClickListener() {
            @Override protected boolean onDoubleClick(MouseEvent event) { return navigate(); }
        }.installOn(tree);
        var jump=new AbstractAction(){@Override public void actionPerformed(ActionEvent e){navigate();}};
        tree.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER,0),"factorio.jump");
        tree.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_F4,0),"factorio.jump");
        tree.getActionMap().put("factorio.jump",jump);
        TreeSpeedSearch.installOn(tree);
        problems.listen(this,()->{if(selected && visible)refresh();});
        refresh();
    }

    private JComponent createToolbar() {
        var actions = new DefaultActionGroup();
        actions.add(new Filters());
        actions.add(new DumbAwareToggleAction("Show Directory Tree",
            "Group files by folder within each module", AllIcons.Actions.ShowAsTree) {
            @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
            @Override public boolean isSelected(AnActionEvent e) { return showTree; }
            @Override public void setSelected(AnActionEvent e, boolean state) {
                showTree = state;
                PropertiesComponent.getInstance(project).setValue(SHOW_TREE, state, false);
                refresh();
            }
        });
        actions.addSeparator();
        var common = CommonActionsManager.getInstance();
        var expander = new DefaultTreeExpander(tree);
        actions.add(common.createExpandAllAction(expander, tree));
        actions.add(common.createCollapseAllAction(expander, tree));
        actions.addSeparator();
        actions.add(DumbAwareAction.create("All Mods", AllIcons.Actions.Selectall, e -> selectAllMods(true)));
        actions.add(DumbAwareAction.create("No Mods", AllIcons.Actions.Unselectall, e -> selectAllMods(false)));
        var toolbar = ActionManager.getInstance().createActionToolbar(ActionPlaces.PROBLEMS_VIEW_TOOLBAR, actions, false);
        toolbar.setTargetComponent(tree);
        return toolbar.getComponent();
    }

    private void selectAllMods(boolean state) {
        modChoices.clear();
        selectNewMods = state;
        refresh();
    }

    private boolean isModSelected(FactorioProblemsModel.Module module) {
        return modChoices.getOrDefault(module.root(), selectNewMods);
    }

    private void selectMod(FactorioProblemsModel.Module module, boolean state) {
        // The popup can stay open while a project reload removes one of its entries.
        if (!modules.contains(module)) return;
        modChoices.put(module.root(), state);
        selectNewMods = modules.stream().allMatch(this::isModSelected);
    }

    private final class Filters extends ActionGroup implements DumbAware {
        Filters() {
            super("Filter Problems", "Filter by severity and mod", AllIcons.Actions.GroupBy);
            setPopup(true);
        }

        @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }

        @Override public AnAction[] getChildren(AnActionEvent e) {
            var items = new ArrayList<AnAction>();
            items.add(Separator.create("Severity"));
            for (var option : SEVERITIES) {
                items.add(checkbox(option.label(), () -> severities.contains(option.level()), state -> {
                    if (state) severities.add(option.level());
                    else severities.remove(option.level());
                }));
            }
            items.add(Separator.create("Mods"));
            for (var module : modules) {
                items.add(checkbox(module.name(), () -> isModSelected(module), state -> selectMod(module, state)));
            }
            return items.toArray(AnAction[]::new);
        }

        private AnAction checkbox(String label, BooleanSupplier checked, Consumer<Boolean> select) {
            var action = new DumbAwareToggleAction() {
                @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.EDT; }
                @Override public boolean isSelected(AnActionEvent e) { return checked.getAsBoolean(); }
                @Override public void setSelected(AnActionEvent e, boolean state) {
                    select.accept(state);
                    refresh();
                }
            };
            // Preserve literal underscores in module names.
            action.getTemplatePresentation().setText(label, false);
            action.getTemplatePresentation().setKeepPopupOnPerform(KeepPopupOnPerform.Always);
            return action;
        }
    }

    @Override public String getName(int count) { return "Factorio"; }
    @Override public String getTabId() { return TAB_ID; }

    // The Problems view adds the provider's component to its content manager after create() returns.
    void attachTo(ContentManager manager) {
        manager.addContentManagerListener(new ContentManagerListener() {
            @Override public void contentAdded(ContentManagerEvent event) {
                if (event.getContent().getComponent() != FactorioProblemsPanel.this) return;
                manager.removeContentManagerListener(this);
                content = event.getContent();
                content.setIcon(FactorioIcons.FDE);
                content.setShouldDisposeContent(true);
                refresh();
            }
        });
    }
    @Override public void selectionChangedTo(boolean selected) { this.selected=selected; if(selected && visible){FactorioServerManager.get(project).startServices();refresh();} }
    @Override public void visibilityChangedTo(boolean visible) { this.visible=visible; if(visible && selected){FactorioServerManager.get(project).startServices();refresh();} }
    @Override public void dispose() { disposed=true; ToolTipManager.sharedInstance().unregisterComponent(tree); }

    void refresh() {
        ApplicationManager.getApplication().assertIsDispatchThread();
        if(disposed || rebuilding)return;
        rebuilding=true;
        try {
            var snapshot=problems.snapshot();
            start.setEnabled(!snapshot.modules().isEmpty() && FactorioSettings.servicesEnabled(project));
            modules = snapshot.modules();
            // A reload can temporarily omit any subset of roots. Only user actions change existing choices.
            for (var module : modules) modChoices.putIfAbsent(module.root(), selectNewMods);
            var selectedMods = modules.stream().filter(this::isModSelected).toList();
            String query=search.getText().trim().toLowerCase(Locale.ROOT);
            var visible=snapshot.problems().stream().filter(p -> isModSelected(p.module()))
                .filter(p -> severities.contains(p.severity()))
                .filter(p->query.isEmpty() || (p.message()+" "+p.source()+" "+p.code()+" "+p.file()+" "+p.module().name()).toLowerCase(Locale.ROOT).contains(query)).toList();
            var expanded=new HashSet<Object>();
            var previousRoot=(DefaultMutableTreeNode)tree.getModel().getRoot();
            var paths=tree.getExpandedDescendants(new TreePath(previousRoot));
            if(paths!=null)while(paths.hasMoreElements())expanded.add(key((DefaultMutableTreeNode)paths.nextElement().getLastPathComponent()));
            Object selection=tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node?key(node):null;
            var root=new DefaultMutableTreeNode();
            for(var module:selectedMods) {
                var entries=visible.stream().filter(p->p.module().equals(module)).toList();
                if(entries.isEmpty())continue;
                var moduleNode = new DefaultMutableTreeNode(new ModuleGroup(module, summary(entries)));
                root.add(moduleNode);
                addFiles(moduleNode, module.root(), entries);
            }
            tree.setModel(new DefaultTreeModel(root));
            var nodes=root.depthFirstEnumeration();
            while(nodes.hasMoreElements()) {
                var node=(DefaultMutableTreeNode)nodes.nextElement(); var path=new TreePath(node.getPath());
                if(expanded.contains(key(node)) || previousRoot.getChildCount()==0 && node.getUserObject() instanceof ModuleGroup)tree.expandPath(path);
                if(selection!=null && Objects.equals(selection,key(node)))tree.setSelectionPath(path);
            }
            tree.getEmptyText().setText(emptyMessage(snapshot, selectedMods.isEmpty()));
            summary.setText(filterSummary(selectedMods) + summary(visible));
            summary.setToolTipText("Latest diagnostics received from Lua and locale/changelog services, including closed files. This view does not run an additional analysis.");
            if(content!=null)content.setDisplayName("Factorio"+(snapshot.problems().isEmpty()?"":" ("+snapshot.problems().size()+")"));
        } finally { rebuilding=false; }
    }

    private String emptyMessage(FactorioProblemsModel.Snapshot snapshot, boolean noModsSelected) {
        if (modules.isEmpty()) return "No Factorio modules configured";
        if (noModsSelected) return "No mods selected. Use Filter Problems or All Mods to show mods.";
        if (severities.isEmpty()) return "No severities selected. Choose a severity in Filter Problems.";
        if (snapshot.problems().isEmpty()) return "No problems reported by Factorio language services";
        return "No problems match these filters";
    }

    private String filterSummary(List<FactorioProblemsModel.Module> selectedMods) {
        var filters = new StringJoiner(" · ", "", " · ").setEmptyValue("");
        if (selectedMods.size() < modules.size()) {
            if (selectedMods.isEmpty()) filters.add("No mods");
            else if (selectedMods.size() == 1) filters.add(selectedMods.getFirst().name());
            else filters.add(selectedMods.size() + " of " + modules.size() + " mods");
        }
        if (severities.isEmpty()) filters.add("No severities");
        else if (severities.size() < SEVERITIES.size()) {
            filters.add(SEVERITIES.stream().filter(s -> severities.contains(s.level()))
                .map(Severity::label).collect(Collectors.joining(", ")));
        }
        return filters.toString();
    }

    private void addFiles(DefaultMutableTreeNode parent, Path directory, List<FactorioProblemsModel.Problem> entries) {
        var folders = new LinkedHashMap<Path, List<FactorioProblemsModel.Problem>>();
        var files = new LinkedHashMap<Path, List<FactorioProblemsModel.Problem>>();
        for (var entry : entries) {
            Path file = entry.file();
            if (showTree && file.getNameCount() > directory.getNameCount() + 1) {
                Path folder = directory.resolve(file.getName(directory.getNameCount()));
                folders.computeIfAbsent(folder, ignored -> new ArrayList<>()).add(entry);
            } else {
                files.computeIfAbsent(file, ignored -> new ArrayList<>()).add(entry);
            }
        }
        // Each folder receives all matching diagnostics below it, including those in deeper folders.
        folders.forEach((folder, problems) -> {
            var node = new DefaultMutableTreeNode(new FolderGroup(folder, problems.size()));
            parent.add(node);
            addFiles(node, folder, problems);
        });
        files.forEach((file, problems) -> {
            var node = new DefaultMutableTreeNode(new FileGroup(file, directory.relativize(file).toString(), problems.size()));
            parent.add(node);
            for (var problem : problems) node.add(new DefaultMutableTreeNode(problem));
        });
    }

    private static String summary(List<FactorioProblemsModel.Problem> entries) {
        var counts = entries.stream().collect(Collectors.groupingBy(FactorioProblemsModel.Problem::severity, Collectors.counting()));
        var parts = new StringJoiner(" · ");
        parts.add(entries.size() + (entries.size() == 1 ? " problem" : " problems"));
        for (var severity : SEVERITIES) parts.add(severity.count(counts.getOrDefault(severity.level(), 0L)));
        return parts.toString();
    }
    private static Object key(DefaultMutableTreeNode node) {
        Object value=node.getUserObject();
        if (value instanceof ModuleGroup group) return group.module().root();
        if (value instanceof FolderGroup folder) return folder.path();
        if (value instanceof FileGroup file) return file.path();
        return value;
    }
    private OpenFileDescriptor descriptor() {
        if(!(tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node))return null;
        Object value=node.getUserObject();
        Path path=value instanceof FactorioProblemsModel.Problem p?p.file():value instanceof FileGroup f?f.path():null;
        if(path==null)return null;
        var file=LocalFileSystem.getInstance().findFileByNioFile(path);
        if(file==null || !file.isValid())return null;
        return value instanceof FactorioProblemsModel.Problem p?new OpenFileDescriptor(project,file,p.line(),p.column()):new OpenFileDescriptor(project,file);
    }
    private boolean navigate() { var descriptor=descriptor(); if(descriptor==null)return false; descriptor.navigate(true); return true; }
    @Override public void uiDataSnapshot(DataSink sink) {
        sink.set(CommonDataKeys.PROJECT,project);
        var descriptor=descriptor();
        if(descriptor!=null) { sink.set(CommonDataKeys.NAVIGATABLE,descriptor); sink.set(CommonDataKeys.VIRTUAL_FILE,descriptor.getFile()); }
    }
    private static final class Renderer extends ColoredTreeCellRenderer {
        @Override public void customizeCellRenderer(JTree tree,Object value,boolean selected,boolean expanded,boolean leaf,int row,boolean focus) {
            setToolTipText(null);
            Object item=((DefaultMutableTreeNode)value).getUserObject();
            if(item instanceof ModuleGroup group) {
                setIcon(FactorioIcons.FACTORIO); append(group.module().name(),SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES);
                append("  " + group.summary(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                setToolTipText(group.module().root().toString());
            }
            else if (item instanceof FolderGroup folder) {
                setIcon(AllIcons.Nodes.Folder);
                append(folder.path().getFileName().toString());
                append(" (" + folder.count() + ")", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                setToolTipText(folder.path().toString());
            }
            else if(item instanceof FileGroup file) { setIcon(AllIcons.FileTypes.Any_type); append(file.label()); append(" ("+file.count()+")",SimpleTextAttributes.GRAYED_ATTRIBUTES); setToolTipText(file.path().toString()); }
            else if(item instanceof FactorioProblemsModel.Problem p) {
                var severity = DiagnosticSeverity.forValue(p.severity());
                setIcon(switch (severity) {
                    case Error -> AllIcons.General.Error;
                    case Warning -> AllIcons.General.Warning;
                    case Information, Hint -> AllIcons.General.Information;
                });
                append(p.message().replace('\n',' '));
                append("  "+(p.line()+1)+":"+(p.column()+1)+"  "+p.source()+(p.code().isEmpty()?"":" ("+p.code()+")"),SimpleTextAttributes.GRAYED_ATTRIBUTES);
                setToolTipText(severity.name() + ": " + p.message());
            }
        }
    }
    public static final class Provider implements ProblemsViewPanelProvider {
        private final Project project;
        public Provider(Project project) { this.project=project; }
        @Override public ProblemsViewTab create() {
            var panel = new FactorioProblemsPanel(project);
            var window = ToolWindowManager.getInstance(project).getToolWindow(ToolWindowId.PROBLEMS_VIEW);
            var manager = window == null ? null : window.getContentManagerIfCreated();
            if (manager != null) panel.attachTo(manager);
            return panel;
        }
    }
}

package de.softwareforge.factorio;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.*;
import com.intellij.ui.components.JBTextField;
import java.awt.FlowLayout;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import javax.swing.*;

/** Stages IDE-wide tools and the installation list until Settings is applied. */
final class FactorioToolchainFields {
    private final TextFieldWithBrowseButton node, cli;
    private final JBTextField commandPath = new JBTextField();
    private final ComboBox<FactorioInstallation> active = new ComboBox<>();
    private final JButton remove = new JButton("Remove");
    private FactorioToolchain.Catalog catalog;
    private final Project project;
    private final Runnable listChanged;

    FactorioToolchainFields(Project project, FactorioForms.Form form, Runnable listChanged) {
        this.project = project;
        this.listChanged = listChanged;
        node = FactorioForms.path(project, "Select Node Executable", false, FactorioToolchain.detectedNode());
        cli = FactorioForms.path(project, "Select FMTK CLI", false, "Use bundled FMTK CLI");
        commandPath.getEmptyText().setText("Use IntelliJ shell PATH");
        form.row("Node", node);
        form.row("FMTK CLI", cli);
        form.row("Command PATH", commandPath);
        form.row("Installation", active);
        var buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
        var add = new JButton("Add…");
        var edit = new JButton("Edit…");
        add.addActionListener(event -> edit(null));
        edit.addActionListener(event -> edit((FactorioInstallation)active.getSelectedItem()));
        remove.addActionListener(event -> {
            catalog.installations.remove(active.getSelectedItem());
            refresh(catalog.installations.getFirst().id);
        });
        buttons.add(add);
        buttons.add(edit);
        buttons.add(remove);
        var detect = new JButton("Detect installations");
        detect.addActionListener(event -> {
            var selected = selection(active);
            for (var item : FactorioInstallation.discover()) {
                if (catalog.installations.stream().noneMatch(existing -> existing.factorio.equals(item.factorio))) {
                    if (catalog.installations.stream().anyMatch(existing -> existing.name.equals(item.name)))
                        item.name += " (" + item.factorio + ")";
                    catalog.installations.add(item);
                    selected = item.id;
                }
            }
            refresh(selected);
        });
        buttons.add(detect);
        form.full(buttons);
    }

    void reset(FactorioToolchain.Catalog stored) {
        catalog = stored.snapshot();
        node.setText(catalog.node);
        cli.setText(catalog.cli);
        commandPath.setText(catalog.commandPath);
        refresh(catalog.installationId);
    }

    private void refresh(String selected) {
        fill(active, selected, null);
        remove.setEnabled(catalog.installations.size() > 1);
        listChanged.run();
    }

    void fill(ComboBox<FactorioInstallation> box, String selected, String inherited) {
        box.removeAllItems();
        if (inherited != null) {
            var item = new FactorioInstallation();
            item.name = inherited;
            box.addItem(item);
        }
        catalog.installations.forEach(box::addItem);
        var match = catalog.find(selected);
        if (match != null) box.setSelectedItem(match);
    }

    static String selection(ComboBox<FactorioInstallation> box) {
        var item = (FactorioInstallation)box.getSelectedItem();
        return item == null ? "" : item.id;
    }

    FactorioToolchain.Catalog values() {
        catalog.node = node.getText().trim();
        catalog.cli = cli.getText().trim();
        catalog.commandPath = commandPath.getText().trim();
        catalog.installationId = selection(active);
        return catalog;
    }

    private void edit(FactorioInstallation original) {
        var form = new FactorioForms.Form();
        var name = new JBTextField();
        var binary = FactorioForms.path(project, "Select Factorio Executable", false, "");
        var docs = FactorioForms.path(project, "Select API JSON Folder", true, "Installation doc-html folder");
        var data = FactorioForms.path(project, "Select Factorio Data Folder", true, "Installation data folder");
        var home = FactorioForms.path(project, "Select Factorio User Data Folder", true, "Default user data folder for this installation");
        form.row("Name", name);
        form.row("Factorio executable", binary);
        form.row("API docs", docs);
        form.row("Game data", data);
        form.row("Factorio home", home);
        home.setToolTipText("User data folder containing mods, saves and script-output");
        binary.getTextField().getDocument().addDocumentListener(new com.intellij.ui.DocumentAdapter() {
            @Override protected void textChanged(javax.swing.event.DocumentEvent event) {
                String executable = binary.getText().trim();
                try {
                    if (executable.isBlank() || !Path.of(executable).isAbsolute()) return;
                    Path root = FactorioInstallation.root(executable);
                    ((JBTextField)docs.getTextField()).getEmptyText().setText(root.resolve("doc-html").toString());
                    ((JBTextField)data.getTextField()).getEmptyText().setText(root.resolve("data").toString());
                } catch (InvalidPathException ignored) { /* Still typing the executable path. */ }
            }
        });
        if (original != null) {
            name.setText(original.name);
            binary.setText(original.factorio);
            docs.setText(original.apiDocs);
            data.setText(original.data);
            home.setText(original.home);
        }
        var dialog = new DialogWrapper(project) {
            { setTitle(original == null ? "Add Factorio Installation" : "Edit Factorio Installation"); init(); }
            @Override protected JComponent createCenterPanel() { return form; }
            @Override protected ValidationInfo doValidate() {
                if (name.getText().isBlank()) return new ValidationInfo("Enter an installation name", name);
                if (catalog.installations.stream().anyMatch(i -> i != original && i.name.equalsIgnoreCase(name.getText().trim())))
                    return new ValidationInfo("Choose a unique installation name", name);
                if (binary.getText().isBlank()) return new ValidationInfo("Select a Factorio executable", binary);
                for (var path : new TextFieldWithBrowseButton[]{binary, docs, data, home}) {
                    try { Path.of(path.getText().trim()); }
                    catch (InvalidPathException e) { return new ValidationInfo("Invalid path", path); }
                }
                return null;
            }
        };
        if (!dialog.showAndGet()) return;
        var item = FactorioInstallation.create(name.getText().trim(), binary.getText().trim());
        item.apiDocs = docs.getText().trim();
        item.data = data.getText().trim();
        item.home = home.getText().trim();
        if (original == null) catalog.installations.add(item);
        else {
            item.id = original.id;
            catalog.installations.set(catalog.installations.indexOf(original), item);
        }
        refresh(item.id);
    }
}

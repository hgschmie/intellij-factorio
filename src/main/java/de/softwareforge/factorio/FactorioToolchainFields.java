package de.softwareforge.factorio;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.ui.components.JBTextField;

/** Edits uncommitted toolchain paths in the settings dialog. */
final class FactorioToolchainFields {
    private final TextFieldWithBrowseButton node, factorio, docs, cli;
    private final JBTextField commandPath = new JBTextField();

    FactorioToolchainFields(Project project, FactorioForms.Form form, boolean overrides) {
        String inherited = "Use IDE setting";
        node = FactorioForms.path(project, "Select Node Executable", false, overrides ? inherited : "Detect Node");
        factorio = FactorioForms.path(project, "Select Factorio Executable", false, overrides ? inherited : "Detect Factorio");
        docs = FactorioForms.path(project, "Select API JSON Folder", true, overrides ? inherited : "Detect from Factorio installation");
        cli = FactorioForms.path(project, "Select FMTK CLI", false, overrides ? inherited : "Use bundled FMTK CLI");
        commandPath.getEmptyText().setText(overrides ? inherited : "Use IntelliJ shell PATH");
        commandPath.setToolTipText("Complete PATH for FMTK commands and hooks. Separate directories with " + java.io.File.pathSeparator + ".");
        form.row("Node", node);
        form.row("Factorio", factorio);
        form.row("API docs", docs);
        form.row("FMTK CLI", cli);
        form.row("Command PATH", commandPath);
    }

    void reset(FactorioToolchain.Paths paths) {
        node.setText(paths.node);
        factorio.setText(paths.factorio);
        docs.setText(paths.apiDocs);
        cli.setText(paths.cli);
        commandPath.setText(paths.commandPath);
    }

    FactorioToolchain.Paths values() {
        var result = new FactorioToolchain.Paths();
        result.node = node.getText().trim();
        result.factorio = factorio.getText().trim();
        result.apiDocs = docs.getText().trim();
        result.cli = cli.getText().trim();
        result.commandPath = commandPath.getText().trim();
        return result;
    }
}

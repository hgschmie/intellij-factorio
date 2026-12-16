package de.softwareforge.factorio;

import com.intellij.ide.projectView.PresentationData;
import com.intellij.ide.projectView.ProjectViewNode;
import com.intellij.ide.projectView.ProjectViewNodeDecorator;
import com.intellij.openapi.module.Module;
import javax.swing.Icon;

/** Shows how the selected Factorio installation finds each mod in the Project tree. */
public final class ModLocationDecorator implements ProjectViewNodeDecorator {
    @Override public void decorate(ProjectViewNode<?> node, PresentationData data) {
        var project = node.getProject();
        if (project == null || project.isDisposed()) return;
        var registry = project.getServiceIfCreated(FactorioModules.class);
        if (registry == null) return;
        var location = registry.location(node.getValue() instanceof Module module ? module : null, node.getVirtualFile());
        if (location != null) decorateLocation(data, location, ModLinkAction.supported());
    }

    static void decorateLocation(PresentationData data, ModLocation location, boolean canLink) {
        switch (location.state()) {
            case DIRECT -> badge(data, FactorioIcons.MOD_IN_FOLDER, "In mods folder", location);
            case LINKED -> badge(data, FactorioIcons.MOD_LINKED, "Linked", location);
            case EXTERNAL -> {
                if (canLink) badge(data, FactorioIcons.MOD_NOT_LINKED, "Not linked", location);
                else error(data, "Outside the mods folder", location);
            }
            case WRONG_NAME -> error(data, "Folder name must match " + location.mod().name() + " in info.json", location);
            case OCCUPIED -> error(data, "Mod name already in use", location);
            case INVALID_HOME -> error(data, "Invalid Factorio home", location);
        }
    }

    private static void badge(PresentationData data, Icon icon, String status, ModLocation location) {
        data.setIcon(icon);
        data.setTooltip(status + " — " + location.entry());
    }

    private static void error(PresentationData data, String reason, ModLocation location) {
        data.setIcon(FactorioIcons.MOD_LOCATION_ERROR);
        data.setTooltip(reason + ". Factorio expects " + location.entry());
    }
}

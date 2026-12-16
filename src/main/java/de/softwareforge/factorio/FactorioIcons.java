package de.softwareforge.factorio;

import com.intellij.openapi.util.IconLoader;
import com.intellij.ui.LayeredIcon;
import javax.swing.Icon;

/** Icons for FDE tools and Factorio game content. */
public final class FactorioIcons {
    private FactorioIcons() {}
    public static final Icon FDE = IconLoader.getIcon("/icons/fde.svg", FactorioIcons.class);
    public static final Icon TOOL_WINDOW = IconLoader.getIcon("/icons/fdeToolWindow.svg", FactorioIcons.class);
    public static final Icon FACTORIO = IconLoader.getIcon("/icons/factorio.png", FactorioIcons.class);
    static final Icon MOD_IN_FOLDER = modIcon("/icons/modInFolder.svg");
    static final Icon MOD_LINKED = modIcon("/icons/modLinked.svg");
    static final Icon MOD_NOT_LINKED = modIcon("/icons/modNotLinked.svg");
    static final Icon MOD_LOCATION_ERROR = modIcon("/icons/modLocationError.svg");

    private static Icon modIcon(String badge) {
        return LayeredIcon.create(FACTORIO, IconLoader.getIcon(badge, FactorioIcons.class));
    }
}

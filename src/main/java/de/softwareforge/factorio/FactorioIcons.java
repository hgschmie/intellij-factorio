package de.softwareforge.factorio;

import com.intellij.openapi.util.IconLoader;
import javax.swing.Icon;

/** Icons for FDE tools and Factorio game content. */
public final class FactorioIcons {
    private FactorioIcons() {}
    public static final Icon FDE = IconLoader.getIcon("/icons/fde.svg", FactorioIcons.class);
    public static final Icon TOOL_WINDOW = IconLoader.getIcon("/icons/fdeToolWindow.svg", FactorioIcons.class);
    public static final Icon FACTORIO = IconLoader.getIcon("/icons/factorio.png", FactorioIcons.class);
}

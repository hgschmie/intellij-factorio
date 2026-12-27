package de.softwareforge.factorio;

import com.google.gson.JsonParser;
import com.intellij.execution.configurations.ConfigurationTypeUtil;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.openapi.util.IconLoader;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.util.ui.JBUI;
import com.intellij.openapi.actionSystem.ActionManager;
import com.redhat.devtools.lsp4ij.dap.DebugMode;
import com.redhat.devtools.lsp4ij.dap.configurations.DAPRunConfiguration;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
import java.util.ArrayList;
import java.util.List;

/** Real platform controls; persistent settings must change only when Apply is called. */
public class FactorioUiTest extends HeavyPlatformTestCase {
    public void testModChoiceUsesTheDisplayedModulesAndHonorsCancel() {
        var first = new ModDiscovery.Mod("first", Path.of("a"), "sample", "1.0.0", "2.0");
        var second = new ModDiscovery.Mod("second", Path.of("b"), "sample", "1.0.0", "2.0");
        var mods = new ArrayList<>(List.of(first, second));
        var dialog = new Toolkit.ModDialog(getProject(), mods);
        var choices = (JComboBox<?>) dialog.getPreferredFocusedComponent();
        assertSame(first, choices.getSelectedItem());
        choices.setSelectedIndex(1);
        mods.removeFirst();
        dialog.close(DialogWrapper.OK_EXIT_CODE);
        assertSame(second, dialog.selection());

        var cancelled = new Toolkit.ModDialog(getProject(), List.of(first, second));
        cancelled.close(DialogWrapper.CANCEL_EXIT_CODE);
        assertNull(cancelled.selection());
    }

    public void testCompactSettingsBrowseControlsAndStagedValues() throws Exception {
        var settings=FactorioSettings.get(getProject());settings.serviceMode="DISABLED";
        String oldNode=FactorioToolchain.forProject(getProject()).node;
        var ui=new FactorioConfigurable(getProject());var component=ui.createComponent();
        assertFalse(ui.isModified());
        var node=field(component,"Node:");
        assertTrue(node.getParent() instanceof TextFieldWithBrowseButton);
        node.setText("/edited/node");assertTrue(ui.isModified());assertEquals(oldNode,FactorioToolchain.forProject(getProject()).node);
        ui.reset();assertFalse(ui.isModified());assertEquals(FactorioToolchain.get().settings(getProject()).node,node.getText());
        var config=field(component,"Package config:");config.setText("/project/package.json");
        ui.apply();assertEquals("/project/package.json",settings.packageConfig);assertFalse(ui.isModified());
        var path = field(component,"Command PATH:");
        path.setText("/custom/tools:/usr/bin:/bin");
        assertTrue(ui.isModified());assertEquals("",settings.commandPath);
        ui.reset();assertEquals("",path.getText());
        path.setText("/custom/tools:/usr/bin:/bin");ui.apply();
        assertEquals("/custom/tools:/usr/bin:/bin",FactorioToolchain.forProject(getProject()).commandPath);
        assertFalse(ui.isModified());
        path.setText("");assertTrue(ui.isModified());
        assertEquals("/custom/tools:/usr/bin:/bin",FactorioToolchain.forProject(getProject()).commandPath);
        ui.apply();ui.reset();
        field(component,"Author name:").setText("Test Author");
        field(component,"Author email:").setText("author@example.com");
        assertEquals("",settings.publishAuthorName);ui.apply();
        assertEquals("Test Author",settings.publishAuthorName);
        assertEquals("author@example.com",settings.publishAuthorEmail);
        ui.reset();assertEquals("Test Author",field(component,"Author name:").getText());
        var addresses=children(component,JCheckBox.class).stream().filter(c -> c.getText().equals("Hide memory addresses in debugger values")).findFirst().orElseThrow();
        assertFalse(addresses.isSelected());addresses.doClick();
        assertTrue(ui.isModified());assertFalse(settings.hideDebugAddresses);
        ui.reset();assertFalse(addresses.isSelected());assertFalse(ui.isModified());
        addresses.doClick();ui.apply();assertTrue(settings.hideDebugAddresses);assertFalse(ui.isModified());
        ui.reset();assertTrue(addresses.isSelected());
        assertFalse(children(component,JCheckBox.class).stream().anyMatch(c -> c.getText().equals("Include hook timing events")));
        var persisted=com.intellij.util.xmlb.XmlSerializer.serialize(settings);
        assertTrue(com.intellij.util.xmlb.XmlSerializer.deserialize(persisted,FactorioSettings.Data.class).hideDebugAddresses);
        assertEquals(3,children(component,TextFieldWithBrowseButton.class).size());
        render(component,"settings.png",760,850);
        for(var browse:children(component,TextFieldWithBrowseButton.class)) {
            assertTrue("Browse button is missing",children(browse,AbstractButton.class).stream().anyMatch(Component::isVisible));
            assertTrue("Single-line field stretched vertically",browse.getHeight()<=browse.getPreferredSize().height+2);
        }
        // GridBagLayout aligns all fields after the widest label in the form.
        var form = SwingUtilities.getAncestorOfClass(FactorioForms.Form.class, node);
        assertNotNull(form);
        var labels = children(form, JLabel.class).stream()
            .filter(label -> label.getParent() == form && label.getLabelFor() != null).toList();
        assertFalse("Settings form has no labelled controls", labels.isEmpty());
        int columnEnd = labels.stream().mapToInt(label -> label.getX() + label.getWidth()).max().orElseThrow();
        for (var label : labels) {
            int gap = SwingUtilities.convertPoint(label.getLabelFor(), 0, 0, form).x - columnEnd;
            assertTrue("Unexpected field gap for " + label.getText() + " " + gap, gap >= 0 && gap <= JBUI.scale(16));
        }
    }
    public void testRunConfigurationBrowsersAndRoundTrip() throws Exception {
        FactorioSettings.get(getProject()).serviceMode="DISABLED";
        var type=new FactorioDebug.Type();
        var configuration=new FactorioDebug.Configuration(getProject(),new FactorioDebug.Factory(type),"UI test");
        configuration.setDapParameters("{\"request\":\"launch\",\"factorioArgs\":[\"--load-game\",\"/save with spaces.zip\",\"--mod-directory\",\"/mods\",\"--config\",\"/config.ini\",\"--disable-audio\"]}");
        var editor=new FactorioDebug.Editor(getProject());editor.resetEditorFrom(configuration);
        var component=editor.createEditor();assertEquals(5,children(component,TextFieldWithBrowseButton.class).size());
        assertEquals("/save with spaces.zip",field(component,"Save ZIP:").getText());
        editor.applyEditorTo(configuration);
        assertTrue(configuration.getDapParameters().contains("/save with spaces.zip"));
        assertTrue(configuration.getDapParameters().contains("--disable-audio"));
        var trace=children(component,JCheckBox.class).stream().filter(c -> c.getText().equals("Enable DAP logging")).findFirst().orElseThrow();
        var saveLog=children(component,JCheckBox.class).stream().filter(c -> c.getText().equals("Save DAP log to file")).findFirst().orElseThrow();
        var directory=field(component,"Output folder:");
        assertFalse(trace.isSelected());assertFalse(saveLog.isEnabled());assertFalse(directory.isEnabled());
        trace.doClick();assertTrue(saveLog.isEnabled());assertFalse(directory.isEnabled());
        saveLog.doClick();assertTrue(directory.isEnabled());
        directory.setText(Path.of(System.getProperty("factorio.test.work"),"dap-ui").toString());
        assertEquals(com.redhat.devtools.lsp4ij.settings.ServerTrace.off,configuration.getServerTrace());
        editor.applyEditorTo(configuration);
        assertEquals(com.redhat.devtools.lsp4ij.settings.ServerTrace.verbose,configuration.getServerTrace());
        assertTrue(configuration.getOptions().getDapLogToFile());
        var xml=new org.jdom.Element("configuration");configuration.writeExternal(xml);
        var restored=new FactorioDebug.Configuration(getProject(),new FactorioDebug.Factory(type),"Restored");restored.readExternal(xml);
        assertEquals(configuration.getOptions().getDapLogDirectory(),restored.getOptions().getDapLogDirectory());
        assertEquals(configuration.getServerTrace(),restored.getServerTrace());
        assertTrue(restored.getOptions().getDapLogToFile());
        var copy=(FactorioDebug.Configuration)restored.clone();
        assertEquals(restored.getOptions().getDapLogDirectory(),copy.getOptions().getDapLogDirectory());
        assertTrue(copy.getOptions().getDapLogToFile());
        editor.resetEditorFrom(restored);assertTrue(trace.isSelected());assertTrue(saveLog.isSelected());
        render(component,"run-configuration.png",760,620);
        trace.doClick();assertFalse(saveLog.isEnabled());assertFalse(directory.isEnabled());
        editor.applyEditorTo(restored);assertEquals(com.redhat.devtools.lsp4ij.settings.ServerTrace.off,restored.getServerTrace());
        // A pre-feature configuration and default folder need no migration.
        restored.readExternal(new org.jdom.Element("configuration"));
        assertEquals(com.redhat.devtools.lsp4ij.settings.ServerTrace.off,restored.getServerTrace());
        assertFalse(restored.getOptions().getDapLogToFile());
        assertEquals(FactorioDebug.Options.defaultLogDirectory(),restored.getOptions().logDirectory());
    }
    public void testEmptyGenericDapConfigurationUsesFactorioDefaults() throws Exception {
        FactorioSettings.get(getProject()).serviceMode = "DISABLED";
        var type = ConfigurationTypeUtil.findConfigurationType("DAPConfiguration");
        var run = (DAPRunConfiguration) type.getConfigurationFactories()[0].createTemplateConfiguration(getProject());
        run.setServerId(FactorioDebug.ID);
        run.setDapParameters("");
        var defaults = new FactorioDebug.Configuration(getProject(), new FactorioDebug.Factory(new FactorioDebug.Type()), "Default");
        // LSP4IJ 0.31 resolves an empty launch through the adapter's registered defaults.
        var original = run.getDapParameters();
        assertEquals(defaults.getDapParameters(), original);
        var editor = new FactorioDebug.Editor(getProject());
        editor.resetEditorFrom(run);
        assertEquals(original, run.getDapParameters());
        editor.applyEditorTo(run);
        assertEquals(defaults.getDapParameters(), run.getDapParameters());
    }

    public void testGenericDapEditorKeepsLaunchAndAttachParametersSeparate() throws Exception {
        FactorioSettings.get(getProject()).serviceMode = "DISABLED";
        var type = ConfigurationTypeUtil.findConfigurationType("DAPConfiguration");
        var run = (DAPRunConfiguration) type.getConfigurationFactories()[0].createTemplateConfiguration(getProject());
        run.setServerId(FactorioDebug.ID);
        String launch = "{\"request\":\"launch\",\"factorioArgs\":[\"--load-game\",\"my save.zip\"]}";
        String attach = "{\"request\":\"attach\",\"port\":1234}";
        run.setDebugMode(DebugMode.LAUNCH);
        run.setDapParameters(launch);
        run.setDebugMode(DebugMode.ATTACH);
        run.setDapParameters(attach);

        var editor = new FactorioDebug.Editor(getProject());
        editor.resetEditorFrom(run);
        assertEquals("my save.zip", field(editor.createEditor(), "Save ZIP:").getText());
        assertEquals(DebugMode.ATTACH, run.getDebugMode());
        assertEquals(attach, run.getDapParameters());
        editor.applyEditorTo(run);
        assertEquals(DebugMode.LAUNCH, run.getDebugMode());
        assertEquals(launch, run.getDapParameters());
        run.setDebugMode(DebugMode.ATTACH);
        assertEquals(attach, run.getDapParameters());
    }

    public void testRunEditorPreservesSharedLaunchOptions() throws Exception {
        FactorioSettings.get(getProject()).serviceMode = "DISABLED";
        var run = new FactorioDebug.Configuration(getProject(), new FactorioDebug.Factory(new FactorioDebug.Type()), "Shared");
        String launch = """
            {"request":"launch", "followSymlinks":false, "custom":{"value":[1,null,true]},
             "factorioArgs":["--disable-audio","--config=old.ini","--load-game","a save.zip","--verbose"]}
            """;
        run.setDapParameters(launch);
        var editor = new FactorioDebug.Editor(getProject());
        editor.resetEditorFrom(run);
        var panel = editor.createEditor();
        children(panel, JCheckBox.class).stream().filter(c -> "Enable DAP logging".equals(c.getText()))
            .findFirst().orElseThrow().doClick();
        editor.applyEditorTo(run);
        assertEquals(launch, run.getDapParameters());

        assertEquals("old.ini", field(panel, "Config file:").getText());
        field(panel, "Config file:").setText("  test profile/config.ini  ");
        editor.applyEditorTo(run);
        assertEquals(JsonParser.parseString(launch.replace("old.ini", "test profile/config.ini")),
            JsonParser.parseString(run.getDapParameters()));
        field(panel, "Config file:").setText("");
        editor.applyEditorTo(run);
        assertEquals(JsonParser.parseString(launch.replace("\"--config=old.ini\",", "")),
            JsonParser.parseString(run.getDapParameters()));
    }

    public void testRunEditorRejectsInvalidLaunchBeforeApplyingOtherChanges() throws Exception {
        FactorioSettings.get(getProject()).serviceMode = "DISABLED";
        var run = new FactorioDebug.Configuration(getProject(), new FactorioDebug.Factory(new FactorioDebug.Type()), "Invalid");
        var editor = new FactorioDebug.Editor(getProject());
        String valid = run.getDapParameters();
        String cwd = run.getWorkingDirectory();
        for (String invalid : List.of("{\"factorioArgs\":[\"--verbose\"", "{\"factorioArgs\":{}}",
                "{\"factorioArgs\":[null]}", "{\"factorioArgs\":[123]}", "{unquoted:true}")) {
            run.setDapParameters(invalid);
            editor.resetEditorFrom(run);
            field(editor.createEditor(), "Working directory:").setText("/edited");
            try {
                editor.applyTo(run);
                fail("Accepted invalid launch configuration " + invalid);
            } catch (ConfigurationException expected) {
                assertTrue(expected.getMessage().contains("Factorio"));
            }
            assertEquals(invalid, run.getDapParameters());
            assertEquals(cwd, run.getWorkingDirectory());
        }
        run.setDapParameters(valid);
        editor.resetEditorFrom(run);
        editor.applyTo(run);
        assertEquals(valid, run.getDapParameters());
    }

    public void testModBadgesFitProjectTreeIcons() throws Exception {
        var panel = new JPanel(new GridLayout(2, 4));
        for (boolean dark : new boolean[]{false, true}) {
            for (var badge : List.of(FactorioIcons.MOD_NOT_LINKED, FactorioIcons.MOD_LINKED,
                    FactorioIcons.MOD_IN_FOLDER, FactorioIcons.MOD_LOCATION_ERROR)) {
                var icon = IconLoader.getDarkIcon(badge, dark);
                assertEquals(16, icon.getIconWidth());
                assertEquals(16, icon.getIconHeight());
                var label = new JLabel(icon);
                label.setOpaque(true);
                label.setBackground(dark ? new Color(0x1E1F22) : new Color(0xF7F8FA));
                panel.add(label);
            }
        }
        render(panel, "mod-badges.png", 128, 64);
    }

    public void testFactorioIconsAndWizard() throws Exception {
        assertEquals(16,FactorioIcons.FACTORIO.getIconWidth());assertEquals(16,FactorioIcons.FACTORIO.getIconHeight());
        assertSame(FactorioIcons.FACTORIO,new FactorioWizard.Type().getNodeIcon(false));
        assertSame(FactorioIcons.FACTORIO,new FactorioImport.Builder().getIcon());
        assertEquals(16, FactorioIcons.FDE.getIconWidth());
        assertSame(FactorioIcons.FDE, ActionManager.getInstance().getAction("SoftwareforgeFactorio").getTemplatePresentation().getIcon());
        var form=new FactorioWizard.Form(getProject());
        form.name.setText("logistics-sensor");form.title.setText("Logistics Sensor");form.author.setText("Mod author");
        render(form.panel,"new-mod.png",620,330);
    }
    static JTextField field(JComponent component,String title) {
        return children(component,JLabel.class).stream().filter(l -> title.equals(l.getText())).map(JLabel::getLabelFor)
            .filter(JTextField.class::isInstance).map(JTextField.class::cast).findFirst().orElseThrow();
    }
    static <T> List<T> children(Component component,Class<T> type) {
        var result=new ArrayList<T>();if(type.isInstance(component))result.add(type.cast(component));
        if(component instanceof Container container)for(var child:container.getComponents())result.addAll(children(child,type));
        return result;
    }
    private void render(JComponent component,String name,int width,int height) throws Exception {
        component.setSize(width,height);layout(component);
        var picture=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);var graphics=picture.createGraphics();
        component.printAll(graphics);graphics.dispose();
        Path target=Path.of(System.getProperty("factorio.test.workspace"),"intellij-factorio/build/reports/ui",name);
        Files.createDirectories(target.getParent());ImageIO.write(picture,"png",target.toFile());
    }
    private static void layout(Container parent) {parent.doLayout();for(var child:parent.getComponents())if(child instanceof Container c)layout(c);}
}

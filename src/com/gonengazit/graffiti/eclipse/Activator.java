package com.gonengazit.graffiti.eclipse;

import org.eclipse.ui.plugin.AbstractUIPlugin;
import org.osgi.framework.BundleContext;

/**
 * The activator class controls the plug-in life cycle
 */
public class Activator extends AbstractUIPlugin {

    // The plug-in ID (must match the ID in your MANIFEST.MF)
    public static final String PLUGIN_ID = "com.yourname.graffiti.eclipse";

    // The shared instance
    private static Activator plugin;
    
    public Activator() {
    }

    @Override
    public void start(BundleContext context) throws Exception {
        super.start(context);
        plugin = this;
        // We do NOT connect automatically anymore. 
        // The user will connect via the menu.
    }

    @Override
    public void stop(BundleContext context) throws Exception {
        plugin = null;
        // Disconnect cleanly when Eclipse closes
        GraffitiClient.getInstance().disconnect();
        super.stop(context);
    }

    /**
     * Returns the shared instance
     */
    public static Activator getDefault() {
        return plugin;
    }
}
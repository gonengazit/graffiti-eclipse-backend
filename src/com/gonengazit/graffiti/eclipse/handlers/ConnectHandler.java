package com.gonengazit.graffiti.eclipse.handlers;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.ui.handlers.HandlerUtil;
import org.eclipse.swt.widgets.Shell;
import com.gonengazit.graffiti.eclipse.GraffitiClient;
import com.gonengazit.graffiti.eclipse.ui.ConnectDialog;

public class ConnectHandler extends AbstractHandler {

    @Override
    public Object execute(ExecutionEvent event) throws ExecutionException {
        Shell shell = HandlerUtil.getActiveWorkbenchWindow(event).getShell();
        
        ConnectDialog dialog = new ConnectDialog(shell);
        if (dialog.open() == ConnectDialog.OK) {
            String host = dialog.getHost();
            int port = dialog.getPort();
            
            try {
                // Attempt connection
                GraffitiClient.getInstance().connect(host, port);
                MessageDialog.openInformation(shell, "Graffiti", "Connected to " + host + ":" + port);
            } catch (Exception e) {
                MessageDialog.openError(shell, "Connection Failed", "Could not connect: " + e.getMessage());
            }
        }
        return null;
    }
}
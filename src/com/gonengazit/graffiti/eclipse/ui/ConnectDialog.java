package com.gonengazit.graffiti.eclipse.ui;

import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

public class ConnectDialog extends TitleAreaDialog {

    private Text txtHost;
    private Text txtPort;
    
    private String host = "localhost";
    private int port = 8501;

    public ConnectDialog(Shell parentShell) {
        super(parentShell);
    }

    @Override
    public void create() {
        super.create();
        setTitle("Connect to Graffiti Server");
        setMessage("Enter the address and port of the Graffiti backend.");
    }

    @Override
    protected Control createDialogArea(Composite parent) {
        Composite area = (Composite) super.createDialogArea(parent);
        Composite container = new Composite(area, SWT.NONE);
        container.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        container.setLayout(new GridLayout(2, false));

        // Host Input
        createLabel(container, "Host:");
        txtHost = new Text(container, SWT.BORDER);
        txtHost.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        txtHost.setText(host);

        // Port Input
        createLabel(container, "Port:");
        txtPort = new Text(container, SWT.BORDER);
        txtPort.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        txtPort.setText(String.valueOf(port));

        return area;
    }

    private void createLabel(Composite container, String text) {
        Label label = new Label(container, SWT.NONE);
        label.setText(text);
    }

    @Override
    protected void okPressed() {
        host = txtHost.getText();
        try {
            port = Integer.parseInt(txtPort.getText());
        } catch (NumberFormatException e) {
            setErrorMessage("Port must be a valid number.");
            return;
        }
        super.okPressed();
    }

    public String getHost() { return host; }
    public int getPort() { return port; }
}

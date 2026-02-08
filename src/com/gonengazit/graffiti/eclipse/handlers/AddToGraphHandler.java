package com.gonengazit.graffiti.eclipse.handlers;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.resources.IFile;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.handlers.HandlerUtil;
import org.eclipse.ui.part.FileEditorInput;
import com.gonengazit.graffiti.eclipse.GraffitiClient;

public class AddToGraphHandler extends AbstractHandler {

    @Override
    public Object execute(ExecutionEvent event) throws ExecutionException {
        IEditorPart editor = HandlerUtil.getActiveEditor(event);

        if (editor != null) {
            ISelection selection = null;
            if (editor.getSite() != null && editor.getSite().getSelectionProvider() != null) {
                selection = editor.getSite().getSelectionProvider().getSelection();
            }
            if (selection == null) {
                selection = HandlerUtil.getCurrentSelection(event);
            }
            ITextSelection textSel = (selection instanceof ITextSelection) ? (ITextSelection) selection : null;
            IEditorInput input = editor.getEditorInput();

            if (input instanceof FileEditorInput) {
                IFile file = ((FileEditorInput) input).getFile();

                int offset = -1;
                String label = null;
                if (textSel != null && textSel.getLength() > 0) {
                    label = textSel.getText();
                    offset = textSel.getOffset();
                } else {
                    ITextViewer viewer = editor.getAdapter(ITextViewer.class);
                    if (viewer != null && viewer.getTextWidget() != null) {
                        offset = viewer.getTextWidget().getCaretOffset();
                    }
                    if (offset < 0 && textSel != null) {
                        offset = textSel.getOffset();
                    }
                }

                String project = file.getProject().getName();
                if (label == null || label.isEmpty()) {
                    label = LanguageBridge.getLabel(editor, offset);
                }
                
                // Prefer language-specific handles; fall back to file:line.
                String address = LanguageBridge.getAddress(editor, offset);

                GraffitiClient.getInstance().addNode(label, address, project, 0);
            }
        }
        return null;
    }
}

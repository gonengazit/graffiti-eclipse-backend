package com.gonengazit.graffiti.eclipse.handlers;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.resources.IFile;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.handlers.HandlerUtil;
import org.eclipse.ui.part.FileEditorInput;
import org.eclipse.ui.texteditor.ITextEditor;
import com.gonengazit.graffiti.eclipse.GraffitiClient;

public class AddLineToGraphHandler extends AbstractHandler {

    @Override
    public Object execute(ExecutionEvent event) throws ExecutionException {
        IEditorPart editor = HandlerUtil.getActiveEditor(event);
        if (editor == null) return null;

        ISelection selection = null;
        if (editor.getSite() != null && editor.getSite().getSelectionProvider() != null) {
            selection = editor.getSite().getSelectionProvider().getSelection();
        }
        if (selection == null) {
            selection = HandlerUtil.getCurrentSelection(event);
        }
        ITextSelection textSel = (selection instanceof ITextSelection) ? (ITextSelection) selection : null;

        IEditorInput input = editor.getEditorInput();
        if (!(input instanceof FileEditorInput)) return null;

        IFile file = ((FileEditorInput) input).getFile();
        int offset = -1;
        if (textSel != null && textSel.getLength() > 0) {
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

        int line = 1;
        IDocument doc = null;
        if (editor instanceof ITextEditor) {
            ITextEditor textEditor = (ITextEditor) editor;
            if (textEditor.getDocumentProvider() != null) {
                doc = textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
            }
        }
        try {
            if (doc != null && offset >= 0) {
                line = doc.getLineOfOffset(Math.max(0, offset)) + 1;
            } else if (textSel != null) {
                line = textSel.getStartLine() + 1;
            }
        } catch (Exception e) {
            line = 1;
        }

        String project = file.getProject().getName();
        String filePath = file.getLocation().toOSString();
        String label = file.getName() + ":" + line;
        String address = filePath + ":" + line;

        GraffitiClient.getInstance().addNode(label, address, project, line);
        return null;
    }
}

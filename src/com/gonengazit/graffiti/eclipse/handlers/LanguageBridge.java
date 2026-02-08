package com.gonengazit.graffiti.eclipse.handlers;

import org.eclipse.core.resources.IFile;
import org.eclipse.jdt.core.*;
import org.eclipse.cdt.core.CCorePlugin;
import org.eclipse.cdt.core.dom.ast.IASTDeclarator;
import org.eclipse.cdt.core.dom.ast.IASTFileLocation;
import org.eclipse.cdt.core.dom.ast.IASTFunctionDefinition;
import org.eclipse.cdt.core.dom.ast.IASTNode;
import org.eclipse.cdt.core.dom.ast.IASTTranslationUnit;
import org.eclipse.cdt.core.index.IIndex;
import org.eclipse.cdt.core.model.*;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.part.FileEditorInput;

public class LanguageBridge {

    public static String getLabel(IEditorPart editor, int offset) {
        // Try Java
        IJavaElement jElem = getJavaElement(editor, offset);
        String javaLabel = getJavaLabel(jElem);
        if (javaLabel != null) return javaLabel;

        // Try C++
        ICElement cElem = getCElement(editor, offset);
        String cLabel = getCLabel(cElem);
        if (cLabel != null) return cLabel;
        String cAstLabel = getCLabelFromAst(editor, offset);
        if (cAstLabel != null) return cAstLabel;

        return "Unknown Node";
    }

    public static String getAddress(IEditorPart editor, int offset) {
        IFile file = ((FileEditorInput) editor.getEditorInput()).getFile();
        String path = file.getLocation().toOSString();
        
        // Use JDT/CDT handles if possible for unique identification
        IJavaElement jElem = getJavaElement(editor, offset);
        IJavaElement jMethod = getJavaMethodAncestor(jElem);
        if (jMethod != null) return jMethod.getHandleIdentifier();
        if (jElem != null) return jElem.getHandleIdentifier();

        ICElement cElem = getCElement(editor, offset);
        ICElement cFunc = getCFunctionAncestor(cElem);
        if (cFunc != null) return cFunc.getHandleIdentifier();
        if (cElem != null) return cElem.getHandleIdentifier();
        String cAstAddress = getCAddressFromAst(editor, offset);
        if (cAstAddress != null) return cAstAddress;

        return path + ":" + offset;
    }

    public static IJavaElement getJavaElement(IEditorPart editor, int offset) {
        try {
            ITypeRoot root = org.eclipse.jdt.ui.JavaUI.getEditorInputTypeRoot(editor.getEditorInput());
            if (root != null) {
                IJavaElement elem = root.getElementAt(offset);
                if (elem == null && offset > 0) {
                    elem = root.getElementAt(offset - 1);
                }
                if (elem == null) {
                    elem = root.getElementAt(offset + 1);
                }
                return elem;
            }
        } catch (Exception e) { /* Not a Java file */ }
        return null;
    }

    public static ICElement getCElement(IEditorPart editor, int offset) {
        try {
            // Correct way to get C element from editor input
            ICElement elem = org.eclipse.cdt.ui.CDTUITools.getEditorInputCElement(editor.getEditorInput());
            if (elem instanceof ITranslationUnit) {
                ITranslationUnit tu = (ITranslationUnit) elem;
                ICElement atOffset = tu.getElementAtOffset(offset);
                if (atOffset == null && offset > 0) {
                    atOffset = tu.getElementAtOffset(offset - 1);
                }
                if (atOffset == null) {
                    atOffset = tu.getElementAtOffset(offset + 1);
                }
                return atOffset;
            }
        } catch (Exception e) { /* Not a C/C++ file */ }
        return null;
    }

    private static String getJavaLabel(IJavaElement elem) {
        if (elem == null) return null;
        IJavaElement method = getJavaMethodAncestor(elem);
        if (method != null) return method.getElementName();
        String name = elem.getElementName();
        return (name != null && !name.isEmpty()) ? name : null;
    }

    private static IJavaElement getJavaMethodAncestor(IJavaElement elem) {
        if (elem == null) return null;
        return elem.getAncestor(IJavaElement.METHOD);
    }

    private static String getCLabel(ICElement elem) {
        if (elem == null) return null;
        ICElement func = getCFunctionAncestor(elem);
        if (func != null) return func.getElementName();
        String name = elem.getElementName();
        return (name != null && !name.isEmpty()) ? name : null;
    }

    private static ICElement getCFunctionAncestor(ICElement elem) {
        if (elem == null) return null;
        ICElement func = elem.getAncestor(ICElement.C_FUNCTION);
        if (func != null) return func;
        func = elem.getAncestor(ICElement.C_METHOD);
        if (func != null) return func;
        func = elem.getAncestor(ICElement.C_FUNCTION_DECLARATION);
        if (func != null) return func;
        return elem.getAncestor(ICElement.C_METHOD_DECLARATION);
    }

    private static ITranslationUnit getTranslationUnit(IEditorPart editor) {
        try {
            ICElement elem = org.eclipse.cdt.ui.CDTUITools.getEditorInputCElement(editor.getEditorInput());
            if (elem instanceof ITranslationUnit) {
                return (ITranslationUnit) elem;
            }
        } catch (Exception e) {
            // Ignore
        }
        return null;
    }

    private static IASTFunctionDefinition getEnclosingFunctionFromAst(IEditorPart editor, int offset) {
        if (offset < 0) return null;
        ITranslationUnit tu = getTranslationUnit(editor);
        if (tu == null) return null;
        IIndex index = null;
        try {
            index = CCorePlugin.getIndexManager().getIndex(tu.getCProject());
            index.acquireReadLock();
            IASTTranslationUnit ast = tu.getAST(index, ITranslationUnit.AST_SKIP_ALL_HEADERS);
            IASTNode node = ast.getNodeSelector(null).findEnclosingNode(offset, 1);
            if (node == null && offset > 0) {
                node = ast.getNodeSelector(null).findEnclosingNode(offset - 1, 1);
            }
            while (node != null && !(node instanceof IASTFunctionDefinition)) {
                node = node.getParent();
            }
            return (node instanceof IASTFunctionDefinition) ? (IASTFunctionDefinition) node : null;
        } catch (Exception e) {
            return null;
        } finally {
            if (index != null) {
                index.releaseReadLock();
            }
        }
    }

    private static String getCLabelFromAst(IEditorPart editor, int offset) {
        IASTFunctionDefinition func = getEnclosingFunctionFromAst(editor, offset);
        if (func == null) return null;
        IASTDeclarator decl = func.getDeclarator();
        if (decl != null && decl.getName() != null) {
            String name = decl.getName().toString();
            return (name != null && !name.isEmpty()) ? name : null;
        }
        return null;
    }

    private static String getCAddressFromAst(IEditorPart editor, int offset) {
        IASTFunctionDefinition func = getEnclosingFunctionFromAst(editor, offset);
        if (func == null) return null;
        IASTFileLocation loc = func.getFileLocation();
        if (loc == null) return null;
        IFile file = ((FileEditorInput) editor.getEditorInput()).getFile();
        String path = file.getLocation().toOSString();
        return path + ":" + loc.getStartingLineNumber();
    }
}

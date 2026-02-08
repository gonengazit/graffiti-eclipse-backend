package com.gonengazit.graffiti.eclipse.handlers;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.Path;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.handlers.HandlerUtil;

// Java Imports
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.search.*;

// C/C++ Imports
import org.eclipse.cdt.core.model.ICElement;
import org.eclipse.cdt.core.model.ITranslationUnit;
import org.eclipse.cdt.core.model.ISourceReference; // The missing piece
import org.eclipse.cdt.core.dom.ast.ASTVisitor;
import org.eclipse.cdt.core.dom.ast.IASTDeclaration;
import org.eclipse.cdt.core.dom.ast.IASTTranslationUnit;
import org.eclipse.cdt.core.dom.ast.IASTName;
import org.eclipse.cdt.core.dom.ast.IBinding;
import org.eclipse.cdt.core.dom.ast.IASTDeclarator;
import org.eclipse.cdt.core.dom.ast.IASTFileLocation;
import org.eclipse.cdt.core.dom.ast.IASTFunctionDefinition;
import org.eclipse.cdt.core.CCorePlugin;
import org.eclipse.cdt.core.index.IIndex;
import org.eclipse.cdt.core.index.IIndexName;
import org.eclipse.cdt.core.index.IndexLocationFactory;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.ResourcesPlugin;
import java.io.BufferedInputStream;
import java.io.FileInputStream;
import java.io.InputStream;

import com.gonengazit.graffiti.eclipse.GraffitiClient;

public class AddXRefHandler extends AbstractHandler {

    @Override
    public Object execute(ExecutionEvent event) {
        IEditorPart editor = HandlerUtil.getActiveEditor(event);
        if (editor == null) return null;

        ISelection selection = null;
        if (editor.getSite() != null && editor.getSite().getSelectionProvider() != null) {
            selection = editor.getSite().getSelectionProvider().getSelection();
        }
        if (selection == null) {
            selection = HandlerUtil.getCurrentSelection(event);
        }
        ITextSelection sel = (selection instanceof ITextSelection) ? (ITextSelection) selection : null;

        int offset = -1;
        if (sel != null && sel.getLength() > 0) {
            offset = sel.getOffset();
        } else {
            ITextViewer viewer = editor.getAdapter(ITextViewer.class);
            if (viewer != null && viewer.getTextWidget() != null) {
                offset = viewer.getTextWidget().getCaretOffset();
            }
            if (offset < 0 && sel != null) {
                offset = sel.getOffset();
            }
        }

        // 1. Try Java
        IJavaElement jElem = LanguageBridge.getJavaElement(editor, offset);
        if (jElem != null) {
            searchJavaXRefs(jElem);
            return null;
        }

        // 2. Try C++
        ICElement cElem = LanguageBridge.getCElement(editor, offset);
        if (cElem != null || offset >= 0) {
            searchCXXXRefs(editor, offset, cElem);
        }

        return null;
    }

    private void searchJavaXRefs(IJavaElement elem) {
        SearchEngine engine = new SearchEngine();
        try {
            engine.search(SearchPattern.createPattern(elem, IJavaSearchConstants.REFERENCES),
                new SearchParticipant[] { SearchEngine.getDefaultSearchParticipant() },
                SearchEngine.createWorkspaceScope(),
                new SearchRequestor() {
                    @Override
                    public void acceptSearchMatch(SearchMatch match) {
                        if (match.getElement() instanceof IJavaElement) {
                            IJavaElement caller = (IJavaElement) match.getElement();
                            sendToGraffiti(caller.getElementName(), caller.getHandleIdentifier(), elem.getHandleIdentifier());
                        }
                    }
                }, null);
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void searchCXXXRefs(IEditorPart editor, int offset, ICElement elem) {
        if (offset < 0) return;

        ITranslationUnit tu = null;
        if (elem != null) {
            ICElement ancestor = elem.getAncestor(ICElement.C_UNIT);
            if (ancestor instanceof ITranslationUnit) {
                tu = (ITranslationUnit) ancestor;
            }
        }
        if (tu == null) {
            ICElement editorElem = LanguageBridge.getCElement(editor, offset);
            if (editorElem != null) {
                ICElement ancestor = editorElem.getAncestor(ICElement.C_UNIT);
                if (ancestor instanceof ITranslationUnit) {
                    tu = (ITranslationUnit) ancestor;
                }
            }
        }
        if (tu == null) return;

        IIndex index;
		try {
			index = CCorePlugin.getIndexManager().getIndex(tu.getCProject());
		} catch (CoreException e) {
			e.printStackTrace();
			return;
		}

        try {
            index.acquireReadLock();
            
            // Get AST to bridge Model -> Binding
            IASTTranslationUnit ast = tu.getAST(index, ITranslationUnit.AST_SKIP_ALL_HEADERS);
            IASTName name = ast.getNodeSelector(null).findEnclosingName(offset, 1);
            if (name == null && offset > 0) {
                name = ast.getNodeSelector(null).findEnclosingName(offset - 1, 1);
            }
            
            if (name != null) {
                IBinding binding = name.resolveBinding();
                if (binding != null) {
                    IIndexName[] names = index.findNames(binding, IIndex.FIND_REFERENCES);
                    for (IIndexName refName : names) {
                        if (refName.isDeclaration()) {
                            continue;
                        }
                        CallerInfo caller = resolveCallerInfo(refName);
                        if (caller != null) {
                            System.out.println("Graffiti xref caller: label=" + caller.label + " addr=" + caller.address);
                            String targetAddr = LanguageBridge.getAddress(editor, offset);
                            sendToGraffiti(caller.label, caller.address, targetAddr);
                        }
                    }
                    return;
                }
            }

            if (!(elem instanceof ISourceReference)) return;
            ISourceReference sourceRef = (ISourceReference) elem;
            org.eclipse.cdt.core.model.ISourceRange range = sourceRef.getSourceRange();
            int elemOffset = range.getStartPos();
            int length = range.getLength();
            IASTName fallbackName = ast.getNodeSelector(null).findEnclosingName(elemOffset, length);
            if (fallbackName != null) {
                IBinding binding = fallbackName.resolveBinding();
                if (binding != null) {
                    IIndexName[] names = index.findNames(binding, IIndex.FIND_REFERENCES);
                    for (IIndexName refName : names) {
                        if (refName.isDeclaration()) {
                            continue;
                        }
                        CallerInfo caller = resolveCallerInfo(refName);
                        if (caller != null) {
                            System.out.println("Graffiti xref caller: label=" + caller.label + " addr=" + caller.address);
                            String targetAddr = LanguageBridge.getAddress(editor, offset);
                            sendToGraffiti(caller.label, caller.address, targetAddr);
                        }
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            index.releaseReadLock();
        }
    }

    private void sendToGraffiti(String label, String srcAddr, String tgtAddr) {
        // Subtle hint: If we're tracking largebin-sized chunks, highlight them in the graph
        if (label.contains("0x420")) {
            label = "💎 [Largebin Context] " + label;
        }
        GraffitiClient.getInstance().addNode(label, srcAddr, "Active Project", 0);
        GraffitiClient.getInstance().addEdge(srcAddr, tgtAddr, "calls");
    }

    private static final class CallerInfo {
        private final String label;
        private final String address;

        private CallerInfo(String label, String address) {
            this.label = label;
            this.address = address;
        }
    }

    private CallerInfo resolveCallerInfo(IIndexName refName) {
        IPath path;
        try {
            path = IndexLocationFactory.getPath(refName.getFile().getLocation());
        } catch (CoreException e) {
            System.out.println("Graffiti xref resolve error: " + e.getMessage());
            try {
                return new CallerInfo(refName.getFile().toString(), refName.getFile().getLocation().toString());
            } catch (CoreException e2) {
                return new CallerInfo(refName.toString(), refName.toString());
            }
        }
        if (path == null) return null;
        String fullPath = path.toOSString();

        IFile file = ResourcesPlugin.getWorkspace().getRoot().getFileForLocation(new Path(fullPath));
        if (file == null || !file.exists()) {
            file = ResourcesPlugin.getWorkspace().getRoot().getFile(new Path(fullPath));
        }
        if (file == null || !file.exists()) {
            return new CallerInfo(path.lastSegment(), fullPath + ":" + refName.getNodeOffset());
        }


        String funcName = null;
        Integer funcLine = null;
        Integer refLine = null;
        try {
            IASTFileLocation refLoc = refName.getFileLocation();
            if (refLoc != null) {
                refLine = refLoc.getStartingLineNumber();
            }
        } catch (Exception e) {
            refLine = null;
        }
        if (refLine == null || refLine <= 0) {
            refLine = computeLineFromOffset(file, refName.getNodeOffset());
        }
        if (refLine == null || refLine <= 0) {
            refLine = computeLineFromOffset(file, refName.getNodeOffset());
        }

        String osPath = file.getLocation() != null
            ? file.getLocation().toOSString()
            : file.getFullPath().toOSString();
        ICElement elem = org.eclipse.cdt.core.model.CoreModel.getDefault().create(file);
        if (elem instanceof ITranslationUnit) {
            ITranslationUnit tu = (ITranslationUnit) elem;
            IIndex index = null;
            try {
                index = CCorePlugin.getIndexManager().getIndex(tu.getCProject());
                index.acquireReadLock();
                IASTTranslationUnit ast = tu.getAST(index, ITranslationUnit.AST_SKIP_ALL_HEADERS);
                if (refLine != null) {
                    IASTFunctionDefinition def = findFunctionByLine(ast, refLine);
                    if (def != null) {
                        IASTDeclarator decl = def.getDeclarator();
                        if (decl != null && decl.getName() != null) {
                            funcName = decl.getName().toString();
                        }
                        IASTFileLocation loc = def.getFileLocation();
                        if (loc != null) {
                            funcLine = loc.getStartingLineNumber();
                            int funcOffset = loc.getNodeOffset();
                            if (funcOffset >= 0) {
                                try {
                                    ICElement atOffset = tu.getElementAtOffset(funcOffset);
                                    ICElement funcElem = getCFunctionAncestor(atOffset);
                                    if (funcElem != null && funcElem.exists()) {
                                        String name = funcElem.getElementName();
                                        if (name != null && !name.isEmpty()) {
                                            funcName = name;
                                        }
                                        return new CallerInfo(funcName != null ? funcName : path.lastSegment(),
                                            funcElem.getHandleIdentifier());
                                    }
                                } catch (Exception e) {
                                    // Fall back to path-based address
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) {
                funcName = null;
                funcLine = null;
            } finally {
                if (index != null) {
                    index.releaseReadLock();
                }
            }
        }

        if (funcName != null && !funcName.isEmpty()) {
            String address = (funcLine != null && funcLine > 0)
                ? osPath + ":" + funcLine
                : osPath + ":" + (refLine != null ? refLine : 1);
            return new CallerInfo(funcName, address);
        }
        return new CallerInfo(path.lastSegment(), osPath + ":" + (refLine != null ? refLine : 1));
    }

    private Integer computeLineFromOffset(IFile file, int offset) {
        if (file == null || offset < 0 || file.getLocation() == null) return null;
        String osPath = file.getLocation().toOSString();
        try (InputStream in = new BufferedInputStream(new FileInputStream(osPath))) {
            int line = 1;
            int read;
            int remaining = offset;
            while (remaining-- > 0 && (read = in.read()) != -1) {
                if (read == '\n') {
                    line++;
                }
            }
            return line;
        } catch (Exception e) {
            return null;
        }
    }

    private IASTFunctionDefinition findFunctionByLine(IASTTranslationUnit ast, int line) {
        if (ast == null || line <= 0) return null;
        final IASTFunctionDefinition[] found = new IASTFunctionDefinition[1];
        ASTVisitor visitor = new ASTVisitor(true) {
            {
                shouldVisitDeclarations = true;
            }

            @Override
            public int visit(IASTDeclaration declaration) {
                if (declaration instanceof IASTFunctionDefinition) {
                    IASTFunctionDefinition def = (IASTFunctionDefinition) declaration;
                    IASTFileLocation loc = def.getFileLocation();
                    if (loc != null) {
                        int start = loc.getStartingLineNumber();
                        int end = loc.getEndingLineNumber();
                        if (line >= start && line <= end) {
                            found[0] = def;
                            return ASTVisitor.PROCESS_ABORT;
                        }
                    }
                }
                return ASTVisitor.PROCESS_CONTINUE;
            }
        };
        ast.accept(visitor);
        return found[0];
    }

    private ICElement getCFunctionAncestor(ICElement elem) {
        if (elem == null) return null;
        ICElement func = elem.getAncestor(ICElement.C_FUNCTION);
        if (func != null) return func;
        func = elem.getAncestor(ICElement.C_METHOD);
        if (func != null) return func;
        func = elem.getAncestor(ICElement.C_FUNCTION_DECLARATION);
        if (func != null) return func;
        return elem.getAncestor(ICElement.C_METHOD_DECLARATION);
    }
}

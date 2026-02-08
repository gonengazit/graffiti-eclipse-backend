package com.gonengazit.graffiti.eclipse;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import org.eclipse.swt.widgets.Display;
import org.eclipse.cdt.core.CCorePlugin;
import org.eclipse.cdt.core.dom.ast.ASTVisitor;
import org.eclipse.cdt.core.dom.ast.IASTDeclaration;
import org.eclipse.cdt.core.dom.ast.IASTDeclarator;
import org.eclipse.cdt.core.dom.ast.IASTFileLocation;
import org.eclipse.cdt.core.dom.ast.IASTFunctionDefinition;
import org.eclipse.cdt.core.dom.ast.IASTTranslationUnit;
import org.eclipse.cdt.core.index.IIndex;
import org.eclipse.cdt.core.model.CoreModel;
import org.eclipse.cdt.core.model.ICElement;
import org.eclipse.cdt.core.model.ITranslationUnit;
import org.eclipse.core.resources.IFile;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;

public class GraffitiClient {
    private Socket socket;
    private DataOutputStream out;
    private DataInputStream in;
    private volatile boolean running = false;
    private String token;
    private final Gson gson = new Gson();
    private static final int MAX_MESSAGE_BYTES = 10 * 1024 * 1024;

    private static GraffitiClient instance;

    public static synchronized GraffitiClient getInstance() {
        if (instance == null) instance = new GraffitiClient();
        return instance;
    }

    public void connect(String host, int port) throws IOException {
        if (socket != null && !socket.isClosed()) {
            socket.close();
        }
        
        loadToken();
        socket = new Socket(host, port);
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        running = true;

        new Thread(this::listenLoop).start();
    }
    
    public void disconnect() {
        running = false;
        try {
            if (out != null) out.close();
            if (in != null) in.close();
            if (socket != null && !socket.isClosed()) socket.close();
        } catch (IOException e) {
            // Log error or ignore
        } finally {
            socket = null;
            out = null;
            in = null;
        }
    }

    private void loadToken() {
        try {
            String userHome = System.getProperty("user.home");
            File tokenFile = new File(userHome, ".graffiti/token");
            if (tokenFile.exists()) {
                this.token = new String(Files.readAllBytes(tokenFile.toPath())).trim();
            }
        } catch (Exception e) {
            System.err.println("Could not load Graffiti token: " + e.getMessage());
        }
    }

    private void listenLoop() {
        try {
            while (running) {
                int length;
                try {
                    length = in.readInt();
                } catch (EOFException eof) {
                    break;
                }
                if (length <= 0 || length > MAX_MESSAGE_BYTES) {
                    throw new IOException("Invalid message length: " + length);
                }
                byte[] payload = new byte[length];
                in.readFully(payload);
                handleMessage(new String(payload, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            running = false;
        }
    }

    // --- Sending Data ---

    public void addNode(String label, String address, String project, int line) {
        JsonObject node = new JsonObject();
        node.addProperty("label", label);
        node.addProperty("address", address);
        node.addProperty("project", project);
        if (line > 0) {
            node.addProperty("line", line);
        }
        node.add("computedProperties", gson.toJsonTree(new Object[0]));

        JsonObject msg = new JsonObject();
        msg.addProperty("type", "addData");
        msg.add("node", node);

        sendJson(msg);
    }

    public void addEdge(String srcAddr, String tgtAddr, String label) {
        JsonObject edge = new JsonObject();
        edge.addProperty("source", srcAddr);
        edge.addProperty("target", tgtAddr);
        edge.addProperty("label", label);

        JsonObject msg = new JsonObject();
        msg.addProperty("type", "addData");
        msg.add("edge", edge);

        sendJson(msg);
    }

    private synchronized void sendJson(JsonObject json) {
        sendJson(gson.toJson(json));
    }

    private synchronized void sendJson(String json) {
        if (socket == null || out == null) return;

        try {
            byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
            
            // 1. Send the length header (4 bytes, Big Endian)
            out.writeInt(jsonBytes.length);
            
            // 2. Send the actual JSON payload
            out.write(jsonBytes);
            
            // 3. Force it out the door
            out.flush();
            
            System.out.println("Sent to Graffiti: " + json);
        } catch (IOException e) {
            System.err.println("Failed to send data. Disconnecting...");
            disconnect();
        }
    }

    // --- Handling Incoming Messages ---

    private void handleMessage(String jsonStr) {
        try {
            JsonObject json = gson.fromJson(jsonStr, JsonObject.class);
            String type = json.has("type") ? json.get("type").getAsString() : null;
            if ("auth_req_v1".equals(type)) {
                if (token == null || token.isEmpty()) {
                    loadToken();
                }
                if (token == null || token.isEmpty()) {
                    System.err.println("Graffiti auth requested, but no token found in ~/.graffiti/token");
                    disconnect();
                    return;
                }
                JsonObject authResp = new JsonObject();
                authResp.addProperty("type", "auth_resp_v1");
                authResp.addProperty("token", token);
                sendJson(authResp);
                return;
            }
            
            // Handle 'pull' or 'jump' requests from server
            if ("pull".equals(type) || "jump".equals(type)) {
                if (json.has("address")) {
                    String address = json.get("address").getAsString();
                    Integer line = null;
                    if (json.has("line") && json.get("line").isJsonPrimitive()) {
                        try {
                            line = json.get("line").getAsInt();
                        } catch (Exception e) {
                            line = null;
                        }
                    }
                    Integer finalLine = line;
                    Display.getDefault().asyncExec(() -> openInEditor(address, finalLine));
                }
                return;
            }

            // Frontend context menu message (no "type")
            if (json.has("address")) {
                String address = json.get("address").getAsString();
                Integer line = null;
                if (json.has("line") && json.get("line").isJsonPrimitive()) {
                    try {
                        line = json.get("line").getAsInt();
                    } catch (Exception e) {
                        line = null;
                    }
                }
                Integer finalLine = line;
                Display.getDefault().asyncExec(() -> openInEditor(address, finalLine));
            }
        } catch (JsonSyntaxException e) {
            System.err.println("Invalid JSON received: " + jsonStr);
        }
    }
    
    private void openGenericFile(String address, Integer lineOverride) {
        // Expected format: /path/to/file:lineNumber or just /path/to/file
        String[] parts = address.split(":");
        String pathStr = parts[0];
        int line = (lineOverride != null && lineOverride > 0)
            ? lineOverride
            : ((parts.length > 1) ? Integer.parseInt(parts[1]) : 1);

        org.eclipse.core.runtime.IPath path = new org.eclipse.core.runtime.Path(pathStr);
        IFile file = org.eclipse.core.resources.ResourcesPlugin.getWorkspace().getRoot().getFileForLocation(path);

        if (file != null && file.exists()) {
            Display.getDefault().asyncExec(() -> {
                try {
                    IWorkbenchPage page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
                    IEditorPart editor = org.eclipse.ui.ide.IDE.openEditor(page, file);
                    revealLine(editor, line);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
        }
    }

    private void openInEditor(String address, Integer lineOverride) {
        Display.getDefault().asyncExec(() -> {
            try {
                // 1. Try JDT Handle
                IJavaElement jElem = JavaCore.create(address);
                if (jElem != null && jElem.exists()) {
                    IEditorPart editor = org.eclipse.jdt.ui.JavaUI.openInEditor(jElem);
                    if (lineOverride != null) {
                        revealLine(editor, lineOverride);
                    }
                    return;
                }

                // 2. Try CDT Handle
                ICElement cElem = CoreModel.create(address);
                if (cElem != null && cElem.exists()) {
                    IEditorPart editor = org.eclipse.cdt.ui.CDTUITools.openInEditor(cElem);
                    if (lineOverride != null) {
                        revealLine(editor, lineOverride);
                    }
                    return;
                }

                // 3. Fallback to File:Line (as implemented previously)
                if (openCdtHandle(address, lineOverride)) {
                    return;
                }
                openGenericFile(address, lineOverride);
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }

    private void revealLine(IEditorPart editor, int line) {
        if (editor instanceof org.eclipse.ui.texteditor.ITextEditor && line > 0) {
            try {
                org.eclipse.ui.texteditor.ITextEditor textEditor =
                    (org.eclipse.ui.texteditor.ITextEditor) editor;
                org.eclipse.jface.text.IDocument doc =
                    textEditor.getDocumentProvider().getDocument(textEditor.getEditorInput());
                int lineOffset = doc.getLineOffset(Math.max(0, line - 1));
                textEditor.selectAndReveal(lineOffset, 0);
            } catch (Exception e) {
                // Ignore selection failures
            }
        }
    }

    private static final class CdtHandleInfo {
        private final IFile file;
        private final String functionName;

        private CdtHandleInfo(IFile file, String functionName) {
            this.file = file;
            this.functionName = functionName;
        }
    }

    private boolean openCdtHandle(String handle, Integer lineOverride) {
        CdtHandleInfo info = parseCdtHandle(handle);
        if (info == null || info.file == null || !info.file.exists()) {
            return false;
        }
        int line = (lineOverride != null && lineOverride > 0) ? lineOverride : 0;
        if (line <= 0) {
            Integer funcLine = findFunctionLine(info.file, info.functionName);
            if (funcLine != null && funcLine > 0) {
                line = funcLine;
            }
        }
        openFileAtLine(info.file, line);
        return true;
    }

    private CdtHandleInfo parseCdtHandle(String handle) {
        if (handle == null || !handle.startsWith("=")) return null;
        int brace = handle.indexOf('{');
        int bracket = handle.indexOf('[');
        if (brace < 0 || bracket < 0 || bracket <= brace) return null;

        String pathPart = handle.substring(1, brace);
        String filePart = handle.substring(brace + 1, bracket);
        if (pathPart.isEmpty() || filePart.isEmpty()) return null;

        int funcStart = bracket + 1;
        int hash = handle.indexOf('#', funcStart);
        int paren = handle.indexOf('(', funcStart);
        int funcEnd = hash;
        if (funcEnd < 0 || (paren >= 0 && paren < funcEnd)) {
            funcEnd = paren;
        }
        if (funcEnd < 0) {
            funcEnd = handle.length();
        }
        String funcName = handle.substring(funcStart, funcEnd);
        if (funcName.isEmpty()) {
            funcName = null;
        }

        String workspacePath = "/" + pathPart + "/" + filePart;
        org.eclipse.core.runtime.IPath path = new org.eclipse.core.runtime.Path(workspacePath);
        IFile file = org.eclipse.core.resources.ResourcesPlugin.getWorkspace().getRoot().getFile(path);
        return new CdtHandleInfo(file, funcName);
    }

    private Integer findFunctionLine(IFile file, String functionName) {
        if (file == null || functionName == null || functionName.isEmpty()) return null;
        ICElement elem = CoreModel.getDefault().create(file);
        if (!(elem instanceof ITranslationUnit)) return null;
        ITranslationUnit tu = (ITranslationUnit) elem;
        IIndex index = null;
        try {
            index = CCorePlugin.getIndexManager().getIndex(tu.getCProject());
            index.acquireReadLock();
            IASTTranslationUnit ast = tu.getAST(index, ITranslationUnit.AST_SKIP_ALL_HEADERS);
            final Integer[] line = new Integer[1];
            ASTVisitor visitor = new ASTVisitor(true) {
                {
                    shouldVisitDeclarations = true;
                }

                @Override
                public int visit(IASTDeclaration declaration) {
                    if (declaration instanceof IASTFunctionDefinition) {
                        IASTFunctionDefinition def = (IASTFunctionDefinition) declaration;
                        IASTDeclarator decl = def.getDeclarator();
                        if (decl != null && decl.getName() != null) {
                            String name = decl.getName().toString();
                            if (functionName.equals(name)) {
                                IASTFileLocation loc = def.getFileLocation();
                                if (loc != null) {
                                    line[0] = loc.getStartingLineNumber();
                                    return ASTVisitor.PROCESS_ABORT;
                                }
                            }
                        }
                    }
                    return ASTVisitor.PROCESS_CONTINUE;
                }
            };
            ast.accept(visitor);
            return line[0];
        } catch (Exception e) {
            return null;
        } finally {
            if (index != null) {
                index.releaseReadLock();
            }
        }
    }

    private void openFileAtLine(IFile file, int line) {
        if (file == null || !file.exists()) return;
        Display.getDefault().asyncExec(() -> {
            try {
                IWorkbenchPage page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
                IEditorPart editor = org.eclipse.ui.ide.IDE.openEditor(page, file);
                revealLine(editor, line);
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }
}

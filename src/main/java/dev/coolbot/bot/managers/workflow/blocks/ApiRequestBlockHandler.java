package dev.coolbot.bot.managers.workflow.blocks;

import com.google.gson.Gson;
import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.utils.GsonUtils;

import javax.net.ssl.SSLHandshakeException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.util.HashMap;
import java.util.Map;

/**
 * Handler for the "api_request" block type.
 * Makes HTTP requests to external APIs.
 */
public class ApiRequestBlockHandler {
    
    private static final Gson gson = GsonUtils.getGson();
    private static final int CONNECT_TIMEOUT_MS = 10000; // 10 seconds
    private static final int READ_TIMEOUT_MS = 30000; // 30 seconds
    
    public static void register(WorkflowBlockRegistry registry) {
        // Register handler
        registry.registerBlock("api_request", ApiRequestBlockHandler::execute);
        
        // Definition is already registered in WorkflowBlockRegistry.registerApiRequestBlock()
        // Just need to register the handler
    }
    
    private static Map<String, Object> execute(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        String urlString = null;
        
        try {
            LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
            Map<String, Object> templateContext = engine.buildContext(context);
            
            // Get URL
            Object urlObj = nodeData.get("url");
            if (urlObj == null) {
                context.logError("API request block missing 'url' field");
                return outputs;
            }
            urlString = engine.render(urlObj.toString(), templateContext);
            
            // Get HTTP method (default: GET)
            String method = "GET";
            Object methodObj = nodeData.get("method");
            if (methodObj != null) {
                method = engine.render(methodObj.toString(), templateContext).toUpperCase();
            }
            
            // Get headers (optional)
            Map<String, String> headers = new HashMap<>();
            Object headersObj = nodeData.get("headers");
            if (headersObj != null) {
                String headersStr = engine.render(headersObj.toString(), templateContext);
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> headersMap = gson.fromJson(headersStr, Map.class);
                    if (headersMap != null) {
                        for (Map.Entry<String, Object> entry : headersMap.entrySet()) {
                            headers.put(entry.getKey(), entry.getValue().toString());
                        }
                    }
                } catch (Exception e) {
                    context.log("Failed to parse headers JSON, using as-is: " + e.getMessage());
                }
            }
            
            // Get body (optional, for POST/PUT/PATCH)
            String body = null;
            Object bodyObj = nodeData.get("body");
            if (bodyObj != null) {
                body = engine.render(bodyObj.toString(), templateContext);
            }

            if (context.isDryRun()) {
                Map<String, Object> preview = new HashMap<>();
                preview.put("url", urlString);
                preview.put("method", method);
                preview.put("headers", headers);
                preview.put("body", body);
                context.addSideEffectPreview("api_request", preview);
                outputs.put("status", 0);
                outputs.put("response", Map.of("dryRun", true));
                outputs.put("response_body", "");
                outputs.put("flow_out", true);
                return outputs;
            }
            
            headers.putIfAbsent("User-Agent", "CoolBot-Workflow/1.0");
            var result = dev.coolbot.bot.utils.GuardedHttp.send(urlString, method, headers, body, 30);
            int statusCode = result.statusCode();
            String responseBody = result.body();

            // Parse response as JSON if possible
            Object responseObj = responseBody;
            try {
                if (responseBody != null && !responseBody.trim().isEmpty()) {
                    responseObj = gson.fromJson(responseBody, Object.class);
                }
            } catch (Exception e) {
                // Not JSON, use as string
                context.log("Response is not JSON, using as string");
            }
            
            // Build response object
            Map<String, Object> responseMap = new HashMap<>();
            responseMap.put("body", responseObj);
            responseMap.put("status", statusCode);
            responseMap.put("headers", result.headers());
            
            outputs.put("response", responseMap);
            outputs.put("response_body", responseBody); // Raw response body as string (for json_parse)
            outputs.put("status", statusCode);
            outputs.put("flow_out", true);
            
            context.log("API request completed: " + method + " " + urlString + " -> " + statusCode);
            
        } catch (SSLHandshakeException e) {
            // SSL/Certificate error - provide detailed diagnostic message
            // Check if the cause is a certificate exception
            Throwable cause = e.getCause();
            Exception certException = (cause instanceof CertificateException) ? (CertificateException) cause : e;
            String errorMsg = analyzeCertificateError(certException, urlString != null ? urlString : "unknown");
            context.logError(errorMsg, e);
            outputs.put("status", -1);
            outputs.put("response", Map.of("error", errorMsg, "type", "SSL_ERROR"));
        } catch (Exception e) {
            context.logError("Error in api_request block: " + e.getMessage(), e);
            // Set error outputs
            outputs.put("status", -1);
            outputs.put("response", Map.of("error", e.getMessage()));
        }
        
        return outputs;
    }
    
    /**
     * Analyzes SSL/certificate exceptions to provide detailed, user-friendly error messages.
     * Identifies specific issues like expired certificates, wrong hostnames, untrusted CAs, etc.
     */
    private static String analyzeCertificateError(Exception e, String urlString) {
        StringBuilder errorMsg = new StringBuilder("SSL certificate validation failed");
        
        // Check for specific certificate issues
        Throwable cause = e.getCause();
        String message = e.getMessage();
        String lowerMessage = message != null ? message.toLowerCase() : "";
        
        // Extract hostname from URL for hostname mismatch detection
        String hostname = null;
        try {
            URL url = new URI(urlString).toURL();
            hostname = url.getHost();
        } catch (Exception ignored) {
            // If we can't parse the URL, continue without hostname
        }
        
        // Check for expired certificate
        if (e instanceof CertificateExpiredException || 
            cause instanceof CertificateExpiredException ||
            lowerMessage.contains("expired") || 
            lowerMessage.contains("notafter")) {
            errorMsg.append(": Certificate has expired");
            if (hostname != null) {
                errorMsg.append(" for ").append(hostname);
            }
            errorMsg.append(". The server's SSL certificate is no longer valid and needs to be renewed.");
            return errorMsg.toString();
        }
        
        // Check for not-yet-valid certificate
        if (e instanceof CertificateNotYetValidException || 
            cause instanceof CertificateNotYetValidException ||
            lowerMessage.contains("not yet valid") ||
            lowerMessage.contains("notbefore")) {
            errorMsg.append(": Certificate is not yet valid");
            if (hostname != null) {
                errorMsg.append(" for ").append(hostname);
            }
            errorMsg.append(". The server's SSL certificate has a start date in the future.");
            return errorMsg.toString();
        }
        
        // Check for hostname mismatch
        if (lowerMessage.contains("hostname") && 
            (lowerMessage.contains("not match") || 
             lowerMessage.contains("doesn't match") ||
             lowerMessage.contains("mismatch") ||
             lowerMessage.contains("no subject alternative names"))) {
            errorMsg.append(": Certificate hostname mismatch");
            if (hostname != null) {
                errorMsg.append(" - certificate is not valid for '").append(hostname).append("'");
            }
            errorMsg.append(". The certificate was issued for a different hostname.");
            return errorMsg.toString();
        }
        
        // Check for untrusted certificate authority
        if (lowerMessage.contains("untrusted") || 
            lowerMessage.contains("not trusted") ||
            lowerMessage.contains("unable to find valid certification path") ||
            lowerMessage.contains("no trusted certificate")) {
            errorMsg.append(": Untrusted certificate authority");
            if (hostname != null) {
                errorMsg.append(" for ").append(hostname);
            }
            errorMsg.append(". The certificate was issued by an untrusted or unknown certificate authority.");
            return errorMsg.toString();
        }
        
        // Check for certificate chain issues
        if (lowerMessage.contains("certificate chain") ||
            lowerMessage.contains("chain") ||
            (cause instanceof CertPathValidatorException)) {
            CertPathValidatorException cpve = null;
            if (cause instanceof CertPathValidatorException) {
                cpve = (CertPathValidatorException) cause;
            } else if (e instanceof CertPathValidatorException) {
                cpve = (CertPathValidatorException) e;
            }
            
            if (cpve != null) {
                CertPathValidatorException.Reason reason = cpve.getReason();
                if (reason == CertPathValidatorException.BasicReason.EXPIRED) {
                    errorMsg.append(": Certificate chain contains an expired certificate");
                } else if (reason == CertPathValidatorException.BasicReason.NOT_YET_VALID) {
                    errorMsg.append(": Certificate chain contains a certificate that is not yet valid");
                } else if (reason == CertPathValidatorException.BasicReason.REVOKED) {
                    errorMsg.append(": Certificate chain contains a revoked certificate");
                } else if (reason == CertPathValidatorException.BasicReason.INVALID_SIGNATURE) {
                    errorMsg.append(": Certificate chain has an invalid signature");
                } else {
                    errorMsg.append(": Certificate chain validation failed (").append(reason).append(")");
                }
            } else {
                errorMsg.append(": Certificate chain validation failed");
            }
            if (hostname != null) {
                errorMsg.append(" for ").append(hostname);
            }
            return errorMsg.toString();
        }
        
        // Check for self-signed certificate
        if (lowerMessage.contains("self signed") || 
            lowerMessage.contains("self-signed")) {
            errorMsg.append(": Self-signed certificate");
            if (hostname != null) {
                errorMsg.append(" for ").append(hostname);
            }
            errorMsg.append(". The certificate is self-signed and not trusted by the system.");
            return errorMsg.toString();
        }
        
        // Check for revoked certificate
        if (lowerMessage.contains("revoked")) {
            errorMsg.append(": Certificate has been revoked");
            if (hostname != null) {
                errorMsg.append(" for ").append(hostname);
            }
            errorMsg.append(". The certificate authority has revoked this certificate.");
            return errorMsg.toString();
        }
        
        // Generic error with original message
        errorMsg.append(": ").append(message != null ? message : "Unknown certificate error");
        if (hostname != null) {
            errorMsg.append(" (hostname: ").append(hostname).append(")");
        }
        return errorMsg.toString();
    }
}

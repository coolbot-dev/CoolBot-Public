package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.Todo;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.*;

public class TodosController {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();
    
    private String path(String route) {
        return URL_SLUG + route;
    }
    
    public TodosController() {
        // GET /todos - Get all todos for the authenticated user
        Spark.get(path("/todos"), this::handleGetTodos);
        
        // POST /todos - Create a new todo
        Spark.post(path("/todos"), this::handleCreateTodo);
        
        // PATCH /todos/:id - Update a todo (toggle completion or update content)
        Spark.patch(path("/todos/:id"), this::handleUpdateTodo);
        
        // DELETE /todos/:id - Delete a todo
        Spark.delete(path("/todos/:id"), this::handleDeleteTodo);
    }
    
    private Object handleGetTodos(Request req, Response res) {
        res.type("application/json");
        
        try {
            String userId = JwtUtils.extractDiscordUserId(req);
            if (userId == null) {
                res.status(401);
                return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, "/todos", req);
            }
            
            UserConfig userConfig = UsersUtils.findUserByID(userId);
            List<Todo> todos = userConfig.getTodos();
            
            // Convert todos to a list of maps for JSON serialization
            List<Map<String, Object>> todosList = new ArrayList<>();
            for (Todo todo : todos) {
                Map<String, Object> todoMap = new HashMap<>();
                todoMap.put("id", todo.getId());
                todoMap.put("content", todo.getContent());
                todoMap.put("completed", todo.isCompleted());
                todoMap.put("createdAt", todo.getCreatedAt());
                todoMap.put("messageLink", todo.getMessageLink());
                todosList.add(todoMap);
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("todos", todosList);
            data.put("count", todosList.size());
            
            return ApiResponse.success(data, "/todos", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve todos", null, "/todos", req);
        }
    }
    
    private Object handleCreateTodo(Request req, Response res) {
        res.type("application/json");
        
        try {
            String userId = JwtUtils.extractDiscordUserId(req);
            if (userId == null) {
                res.status(401);
                return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, "/todos", req);
            }
            
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            if (body == null || !body.has("content")) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Missing required field: content", null, "/todos", req);
            }
            
            String content = body.get("content").getAsString();
            if (content == null || content.trim().isEmpty()) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Content cannot be empty", null, "/todos", req);
            }
            
            String messageLink = null;
            if (body.has("messageLink") && !body.get("messageLink").isJsonNull()) {
                messageLink = body.get("messageLink").getAsString();
            }
            
            UserConfig userConfig = UsersUtils.findUserByID(userId);
            Todo todo;
            if (messageLink != null) {
                todo = new Todo(content.trim(), messageLink);
            } else {
                todo = new Todo(content.trim());
            }
            
            userConfig.addTodo(todo).updateSelf();

            RealtimeEvents.publishTodoUpdated(userId, todo.getId(), "created");
            
            Map<String, Object> todoMap = new HashMap<>();
            todoMap.put("id", todo.getId());
            todoMap.put("content", todo.getContent());
            todoMap.put("completed", todo.isCompleted());
            todoMap.put("createdAt", todo.getCreatedAt());
            todoMap.put("messageLink", todo.getMessageLink());
            
            return ApiResponse.success(todoMap, "/todos", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create todo", null, "/todos", req);
        }
    }
    
    private Object handleUpdateTodo(Request req, Response res) {
        res.type("application/json");
        
        try {
            String userId = JwtUtils.extractDiscordUserId(req);
            if (userId == null) {
                res.status(401);
                return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, "/todos/:id", req);
            }
            
            String todoId = req.params(":id");
            if (todoId == null || todoId.isEmpty()) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Missing todo ID", null, "/todos/:id", req);
            }
            
            UserConfig userConfig = UsersUtils.findUserByID(userId);
            Todo todo = userConfig.getTodo(todoId);
            
            if (todo == null) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Todo not found", null, "/todos/:id", req);
            }
            
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            if (body != null) {
                if (body.has("completed")) {
                    boolean completed = body.get("completed").getAsBoolean();
                    todo.setCompleted(completed);
                }
                if (body.has("content")) {
                    String content = body.get("content").getAsString();
                    if (content != null && !content.trim().isEmpty()) {
                        todo.setContent(content.trim());
                    }
                }
            }
            
            userConfig.updateSelf();

            RealtimeEvents.publishTodoUpdated(userId, todo.getId(), "updated");
            
            Map<String, Object> todoMap = new HashMap<>();
            todoMap.put("id", todo.getId());
            todoMap.put("content", todo.getContent());
            todoMap.put("completed", todo.isCompleted());
            todoMap.put("createdAt", todo.getCreatedAt());
            todoMap.put("messageLink", todo.getMessageLink());
            
            return ApiResponse.success(todoMap, "/todos/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update todo", null, "/todos/:id", req);
        }
    }
    
    private Object handleDeleteTodo(Request req, Response res) {
        res.type("application/json");
        
        try {
            String userId = JwtUtils.extractDiscordUserId(req);
            if (userId == null) {
                res.status(401);
                return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, "/todos/:id", req);
            }
            
            String todoId = req.params(":id");
            if (todoId == null || todoId.isEmpty()) {
                res.status(400);
                return ApiResponse.error("VALIDATION_ERROR", "Missing todo ID", null, "/todos/:id", req);
            }
            
            UserConfig userConfig = UsersUtils.findUserByID(userId);
            boolean removed = userConfig.removeTodo(todoId);
            
            if (!removed) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Todo not found", null, "/todos/:id", req);
            }
            
            userConfig.updateSelf();

            RealtimeEvents.publishTodoUpdated(userId, todoId, "deleted");
            
            Map<String, Object> data = new HashMap<>();
            data.put("success", true);
            data.put("message", "Todo deleted");
            
            return ApiResponse.success(data, "/todos/:id", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete todo", null, "/todos/:id", req);
        }
    }
}

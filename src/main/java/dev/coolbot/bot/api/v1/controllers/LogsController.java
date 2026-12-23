package dev.coolbot.bot.api.v1.controllers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.operator.OwnerAuth;
import dev.coolbot.bot.utils.Log;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class LogsController {
	private static final String URL_SLUG = "/api/v1";

	public LogsController() {
		Spark.get(path("/logs"), this::handleListLogs);
		Spark.get(path("/logs/:name"), this::handleGetLogFile);
	}

	private String path(String path) {
		return URL_SLUG + path;
	}

	private Object handleListLogs(Request req, Response res) {
		if (!OwnerAuth.isBotOwner(req)) {
			res.status(403);
			return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/logs", req);
		}

		File logsDir = new File(Bot.config.getDirectory() + Bot.fileSep + "Logs");
		if (!logsDir.exists() || !logsDir.isDirectory()) {
			return ApiResponse.success(Collections.emptyList(), "/logs", req);
		}

		File[] files = logsDir.listFiles((dir, name) -> name != null && name.endsWith(".log"));
		List<Map<String, Object>> result = new ArrayList<>();
		if (files != null) {
			Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
			for (File f : files) {
				Map<String, Object> info = new HashMap<>();
				info.put("name", f.getName());
				info.put("size", f.length());
				info.put("lastModified", f.lastModified());
				result.add(info);
			}
		}

		return ApiResponse.success(result, "/logs", req);
	}

	private Object handleGetLogFile(Request req, Response res) {
		if (!OwnerAuth.isBotOwner(req)) {
			res.status(403);
			return ApiResponse.error("FORBIDDEN", "Bot owner access required", null, "/logs/:name", req);
		}

		String name = req.params(":name");
		if (name == null || name.trim().isEmpty()) {
			res.status(400);
			return ApiResponse.error("VALIDATION_ERROR", "name is required", "name", "/logs/:name", req);
		}
		// Only allow safe filenames
		if (!name.matches("[A-Za-z0-9._-]+")) {
			res.status(400);
			return ApiResponse.error("VALIDATION_ERROR", "Invalid file name", "name", "/logs/:name", req);
		}

		File logsDir = new File(Bot.config.getDirectory() + Bot.fileSep + "Logs");
		try {
			File file = new File(logsDir, name);
			String logsCanonical = logsDir.getCanonicalPath();
			String fileCanonical = file.getCanonicalPath();
			if (!fileCanonical.startsWith(logsCanonical + File.separator)) {
				res.status(403);
				return ApiResponse.error("FORBIDDEN", "Invalid file path", "name", "/logs/:name", req);
			}

			if (!file.exists() || !file.isFile()) {
				res.status(404);
				return ApiResponse.error("NOT_FOUND", "Log file not found", "name", "/logs/:name", req);
			}

			res.type("text/plain; charset=utf-8");
			res.header("Content-Disposition", "inline; filename=\"" + file.getName() + "\"");
			return java.nio.file.Files.readString(file.toPath(), StandardCharsets.UTF_8);
		} catch (Exception e) {
			Log.logStackTrace(e);
			res.status(500);
			return ApiResponse.error("INTERNAL_ERROR", "Failed to read log file", null, "/logs/:name", req);
		}
	}
}


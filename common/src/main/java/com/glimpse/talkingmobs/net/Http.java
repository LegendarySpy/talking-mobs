package com.glimpse.talkingmobs.net;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

public final class Http {
	private static final HttpClient CLIENT = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(5))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();

	public static class NoEndpoint extends RuntimeException {
		public NoEndpoint(String message) {
			super(message);
		}
	}

	private Http() {
	}

	private static final String[] PATHS = {"/chat/completions", "/audio/transcriptions", "/models"};

	public static String base(String endpoint) {
		String trimmed = endpoint == null ? "" : endpoint.strip();
		if (trimmed.isEmpty()) {
			return "";
		}
		trimmed = trimmed.replaceAll("/+$", "");
		for (String path : PATHS) {
			if (trimmed.endsWith(path)) {
				trimmed = trimmed.substring(0, trimmed.length() - path.length());
				break;
			}
		}
		return hasPath(trimmed) ? trimmed : trimmed + "/v1";
	}

	private static boolean hasPath(String url) {
		try {
			String path = URI.create(url).getPath();
			return path != null && !path.isEmpty() && !path.equals("/");
		} catch (RuntimeException err) {
			return true;
		}
	}

	public static HttpRequest.Builder request(String endpoint, String path, String apiKey) {
		String base = base(endpoint);
		if (base.isEmpty()) {
			throw new NoEndpoint("no endpoint is set");
		}
		HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path));
		if (apiKey != null && !apiKey.isBlank()) {
			builder.header("Authorization", "Bearer " + apiKey);
		}
		return builder;
	}

	public static <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler)
			throws IOException, InterruptedException {
		return CLIENT.send(request, handler);
	}

	public static String unreachable(String endpoint, Exception err) {
		String base = base(endpoint);
		if (err instanceof ConnectException) {
			return "nothing is listening at " + base;
		}
		if (err instanceof UnknownHostException) {
			return "cannot find the host in " + base;
		}
		if (err instanceof HttpTimeoutException) {
			return base + " did not answer in time";
		}
		return base + " could not be reached (" + err.getClass().getSimpleName() + ")";
	}

	public static String rejected(int status, String body, boolean hasKey) {
		return switch (status) {
			case 401 -> hasKey ? "the API key was rejected" : "this endpoint needs an API key";
			case 403 -> hasKey
					? "the API key is not allowed to use this"
					: "access refused, and no API key is set";
			case 404 -> "no such endpoint here; check the URL, and the model name";
			case 413 -> "the request was too large; try a lower vision width";
			case 429 -> "rate limited or out of quota";
			default -> status >= 500
					? "the server is having trouble (" + status + ")"
					: "the server returned " + status + ": " + brief(body);
		};
	}

	public static String brief(String body) {
		String trimmed = body == null ? "" : body.strip();
		return trimmed.length() > 180 ? trimmed.substring(0, 180) + "..." : trimmed;
	}
}

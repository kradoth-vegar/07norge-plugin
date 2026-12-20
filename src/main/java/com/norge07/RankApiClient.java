package com.norge07;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Talks to the Discord bot's rank API. All calls are asynchronous and run on
 * the OkHttp thread pool; callbacks are invoked on that pool, never on the
 * client thread.
 */
@Slf4j
@Singleton
class RankApiClient
{
	private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

	private final OkHttpClient httpClient;
	/** For /pending/wait, which the bot keeps open for up to 25 seconds. */
	private final OkHttpClient waitClient;
	private final Gson gson;
	private final Norge07Config config;

	@Inject
	RankApiClient(OkHttpClient httpClient, Gson gson, Norge07Config config)
	{
		this.httpClient = httpClient;
		this.waitClient = httpClient.newBuilder().readTimeout(45, TimeUnit.SECONDS).build();
		this.gson = gson;
		this.config = config;
	}

	/**
	 * Result of an API call. {@code status} is the HTTP status, or 0 when the
	 * request never got a response (no network, bad URL, ...).
	 */
	static class Result<T>
	{
		final int status;
		final T body;
		final String errorCode;
		final String message;

		Result(int status, T body, String errorCode, String message)
		{
			this.status = status;
			this.body = body;
			this.errorCode = errorCode;
			this.message = message;
		}

		boolean ok()
		{
			return status >= 200 && status < 300 && body != null;
		}
	}

	boolean isConfigured()
	{
		return baseUrl() != null && !config.token().trim().isEmpty();
	}

	void me(Consumer<Result<ApiResponses.Me>> callback)
	{
		get("me", ApiResponses.Me.class, callback);
	}

	void pending(Consumer<Result<ApiResponses.Pending>> callback)
	{
		get("pending", ApiResponses.Pending.class, callback);
	}

	/**
	 * Waits until the approved rank-ups differ from {@code since} (the bot answers at once if they
	 * already do, else after up to 25 seconds). Returns the call so it can be cancelled, or null.
	 */
	Call pendingWait(String since, Consumer<Result<ApiResponses.Pending>> callback)
	{
		HttpUrl url = url("pending/wait");
		if (url == null)
		{
			callback.accept(new Result<>(0, null, "bad_url", "Invalid API URL"));
			return null;
		}
		url = url.newBuilder().addQueryParameter("since", since == null ? "" : since).build();
		Call call = waitClient.newCall(baseRequest(url).get().build());
		enqueue(call, ApiResponses.Pending.class, callback);
		return call;
	}

	void links(Consumer<Result<ApiResponses.Links>> callback)
	{
		get("links", ApiResponses.Links.class, callback);
	}

	void completed(ApiResponses.Completed body, Consumer<Result<ApiResponses.Error>> callback)
	{
		post("completed", body, callback);
	}

	private <T> void get(String path, Class<T> type, Consumer<Result<T>> callback)
	{
		HttpUrl url = url(path);
		if (url == null)
		{
			callback.accept(new Result<>(0, null, "bad_url", "Invalid API URL"));
			return;
		}
		execute(baseRequest(url).get().build(), type, callback);
	}

	void notInClan(ApiResponses.NotInClan body, Consumer<Result<ApiResponses.Error>> callback)
	{
		post("not-in-clan", body, callback);
	}

	void ranks(Consumer<Result<ApiResponses.Ranks>> callback)
	{
		get("ranks", ApiResponses.Ranks.class, callback);
	}

	void notes(Consumer<Result<ApiResponses.Notes>> callback)
	{
		get("notes", ApiResponses.Notes.class, callback);
	}

	void members(Consumer<Result<ApiResponses.Members>> callback)
	{
		get("members", ApiResponses.Members.class, callback);
	}

	void dismiss(ApiResponses.Dismiss body, Consumer<Result<ApiResponses.Error>> callback)
	{
		post("dismiss", body, callback);
	}

	void lastSeen(ApiResponses.LastSeen body, Consumer<Result<ApiResponses.Error>> callback)
	{
		post("last-seen", body, callback);
	}

	void chat(ApiResponses.Chat body, Consumer<Result<ApiResponses.Error>> callback)
	{
		post("chat", body, callback);
	}

	void linkVerify(ApiResponses.LinkVerify body, Consumer<Result<ApiResponses.Error>> callback)
	{
		post("link-verify", body, callback);
	}

	void roster(Consumer<Result<ApiResponses.Roster>> callback)
	{
		get("roster", ApiResponses.Roster.class, callback);
	}

	void sendRoster(ApiResponses.RosterUpload body, Consumer<Result<ApiResponses.Error>> callback)
	{
		post("roster", body, callback);
	}

	void rankChanged(ApiResponses.RankChanged body, Consumer<Result<ApiResponses.Error>> callback)
	{
		post("rank-changed", body, callback);
	}

	void restored(ApiResponses.Restored body, Consumer<Result<ApiResponses.Error>> callback)
	{
		post("restored", body, callback);
	}

	/**
	 * Edits a member (path link, modge, note or note-delete under /member/). The reply holds the member as the
	 * bot knows it after the change.
	 */
	void editMember(String path, Object body, Consumer<Result<ApiResponses.MemberUpdate>> callback)
	{
		post("member/" + path, body, ApiResponses.MemberUpdate.class, callback);
	}

	/** POSTs {@code body} as JSON; the reply ({"ok": true} or an error) is parsed into {@link ApiResponses.Error}. */
	private void post(String path, Object body, Consumer<Result<ApiResponses.Error>> callback)
	{
		post(path, body, ApiResponses.Error.class, callback);
	}

	private <T> void post(String path, Object body, Class<T> type, Consumer<Result<T>> callback)
	{
		HttpUrl url = url(path);
		if (url == null)
		{
			callback.accept(new Result<>(0, null, "bad_url", "Invalid API URL"));
			return;
		}
		Request request = baseRequest(url)
			.post(RequestBody.create(JSON, gson.toJson(body)))
			.build();
		execute(request, type, callback);
	}

	private Request.Builder baseRequest(HttpUrl url)
	{
		return new Request.Builder()
			.url(url)
			.header("Authorization", "Bearer " + config.token().trim())
			.header("Accept", "application/json");
	}

	private <T> void execute(Request request, Class<T> type, Consumer<Result<T>> callback)
	{
		enqueue(httpClient.newCall(request), type, callback);
	}

	private <T> void enqueue(Call newCall, Class<T> type, Consumer<Result<T>> callback)
	{
		Request request = newCall.request();
		newCall.enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				log.debug("Rank API request to {} failed", request.url(), e);
				callback.accept(new Result<>(0, null, "network", e.getMessage()));
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				try (ResponseBody responseBody = response.body())
				{
					String text = responseBody == null ? "" : responseBody.string();
					if (response.isSuccessful())
					{
						callback.accept(new Result<>(response.code(), gson.fromJson(text, type), null, null));
						return;
					}

					String code = null;
					String message = null;
					try
					{
						ApiResponses.Error error = gson.fromJson(text, ApiResponses.Error.class);
						if (error != null)
						{
							code = error.getError();
							message = error.getMessage();
						}
					}
					catch (JsonParseException ignored)
					{
						// Not a JSON error body (e.g. from a proxy); fall through with status only.
					}
					log.debug("Rank API {} returned {}: {}", request.url(), response.code(), code);
					callback.accept(new Result<>(response.code(), null, code, message));
				}
				catch (IOException | JsonParseException e)
				{
					log.debug("Could not read rank API response from {}", request.url(), e);
					callback.accept(new Result<>(response.code(), null, "bad_response", e.getMessage()));
				}
			}
		});
	}

	/**
	 * Turns a discord.com link to a channel or user into a link to the bot's page that opens it in the
	 * Discord app (LinkBrowser can only open http/https links). Other links are returned unchanged.
	 */
	String appLink(String discordUrl)
	{
		HttpUrl base = baseUrl();
		HttpUrl target = discordUrl == null ? null : HttpUrl.parse(discordUrl);
		if (base == null || target == null
			|| !(target.host().equals("discord.com") || target.host().equals("discordapp.com")))
		{
			return discordUrl;
		}
		List<String> segments = target.pathSegments();
		if (segments.isEmpty() || !("channels".equals(segments.get(0)) || "users".equals(segments.get(0))))
		{
			return discordUrl;
		}
		HttpUrl.Builder builder = new HttpUrl.Builder()
			.scheme(base.scheme())
			.host(base.host())
			.port(base.port())
			.addPathSegment("open");
		for (String segment : segments)
		{
			if (!segment.isEmpty())
			{
				builder.addPathSegment(segment);
			}
		}
		return builder.build().toString();
	}

	private HttpUrl baseUrl()
	{
		String raw = Norge07Config.DEFAULT_API_URL;
		if (raw == null || raw.trim().isEmpty())
		{
			return null;
		}
		return HttpUrl.parse(raw.trim());
	}

	private HttpUrl url(String path)
	{
		HttpUrl base = baseUrl();
		if (base == null)
		{
			return null;
		}
		HttpUrl.Builder builder = base.newBuilder();
		// Tolerate a trailing slash in the configured URL.
		String lastSegment = base.pathSegments().get(base.pathSegments().size() - 1);
		if (lastSegment.isEmpty())
		{
			builder.removePathSegment(base.pathSegments().size() - 1);
		}
		return builder.addPathSegments(path).build();
	}
}

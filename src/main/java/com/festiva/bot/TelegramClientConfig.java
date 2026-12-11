package com.festiva.bot;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import okhttp3.OkHttpClient;
import java.time.Duration;

@Configuration
@SuppressWarnings("unused")
public class TelegramClientConfig {

    @Bean
    public TelegramClient telegramClient(@Value("${telegram.bot.token}") String token) {
        return new OkHttpTelegramClient(senderHttpClient(), token);
    }
    static OkHttpClient senderHttpClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(Duration.ofSeconds(3)).readTimeout(Duration.ofSeconds(5))
                .callTimeout(Duration.ofSeconds(10)).retryOnConnectionFailure(false).followRedirects(false)
                .addInterceptor(chain -> {
                    var request = chain.request();
                    var body = request.body();
                    if (body != null && request.url().encodedPath().toLowerCase(java.util.Locale.ROOT).endsWith("/sendmessage")) {
                        // Also prevent HTTP 503/Retry-After follow-ups inside OkHttp.
                        var oneShot = new okhttp3.RequestBody() {
                            public okhttp3.MediaType contentType() { return body.contentType(); }
                            public long contentLength() throws java.io.IOException { return body.contentLength(); }
                            public void writeTo(okio.BufferedSink sink) throws java.io.IOException { body.writeTo(sink); }
                            public boolean isOneShot() { return true; }
                        };
                        request = request.newBuilder().method(request.method(), oneShot).build();
                    }
                    return chain.proceed(request);
                }).build();
    }
}

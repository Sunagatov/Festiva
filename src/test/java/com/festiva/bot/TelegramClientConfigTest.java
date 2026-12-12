package com.festiva.bot;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class TelegramClientConfigTest {
    @Test void sendMessageCannotBeRetriedInsideHttpClientOn503OrRedirect() throws Exception {
        for (int status : new int[]{503,307}) {
            var requests = new AtomicInteger();
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/", exchange -> {
                requests.incrementAndGet(); exchange.getRequestBody().readAllBytes();
                exchange.getResponseHeaders().add("Retry-After","0");
                exchange.getResponseHeaders().add("Location","/botfixture/sendmessage");
                exchange.sendResponseHeaders(status,-1); exchange.close();
            });
            server.start();
            try {
                var client = TelegramClientConfig.senderHttpClient();
                var request = new okhttp3.Request.Builder().url("http://127.0.0.1:"+server.getAddress().getPort()+"/botfixture/sendmessage")
                        .post(okhttp3.RequestBody.create("{}",okhttp3.MediaType.get("application/json"))).build();
                try(var response = client.newCall(request).execute()) { assertThat(response.code()).isEqualTo(status); }
                assertThat(requests.get()).isEqualTo(1);
            } finally { server.stop(0); }
        }
    }
}

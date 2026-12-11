package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.security.restclient.JeapOAuth2RestClientBuilderFactory;
import com.sun.net.httpserver.HttpServer;
import org.mockito.Mockito;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * The deployment-log webhook of a Doc Service, as a plain HTTP server: it records every call and answers with the
 * status it is told to.
 */
final class DocServiceWebhookStub {

    static final String PATH = "/doc-service/api/deployment-log/webhook";

    record Call(String authorization, String contentType, String body) {
    }

    private final HttpServer server;
    private final BlockingQueue<Call> calls = new LinkedBlockingQueue<>();
    private volatile int status = 202;

    private DocServiceWebhookStub(HttpServer server) {
        this.server = server;
    }

    static DocServiceWebhookStub start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            DocServiceWebhookStub stub = new DocServiceWebhookStub(server);
            server.createContext(PATH, exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                stub.calls.add(new Call(exchange.getRequestHeaders().getFirst("Authorization"),
                        exchange.getRequestHeaders().getFirst("Content-Type"), body));
                exchange.sendResponseHeaders(stub.status, -1);
                exchange.close();
            });
            server.start();
            return stub;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Stands in for the client-credentials token of the webhook's client registration: the client is built when its
     * bean is created, so the factory has to answer before any test runs.
     */
    static JeapOAuth2RestClientBuilderFactory restClientBuilderFactory(String authorization) {
        JeapOAuth2RestClientBuilderFactory factory = Mockito.mock(JeapOAuth2RestClientBuilderFactory.class);
        Mockito.when(factory.createForClientRegistryId(Mockito.anyString()))
                .thenAnswer(invocation -> RestClient.builder().defaultHeader(HttpHeaders.AUTHORIZATION, authorization));
        return factory;
    }

    String url() {
        return "http://localhost:" + server.getAddress().getPort() + PATH;
    }

    void answerWith(int newStatus) {
        this.status = newStatus;
    }

    void reset() {
        calls.clear();
        status = 202;
    }

    /**
     * @return the next call, waiting for it
     */
    Call nextCall() throws InterruptedException {
        Call call = calls.poll(10, TimeUnit.SECONDS);
        if (call == null) {
            throw new AssertionError("The Doc Service webhook was not called");
        }
        return call;
    }

    /**
     * @return the calls arriving within the given time
     */
    List<Call> callsWithin(Duration duration) throws InterruptedException {
        Thread.sleep(duration.toMillis());
        List<Call> received = new ArrayList<>();
        calls.drainTo(received);
        return received;
    }

    void stop() {
        server.stop(0);
    }
}

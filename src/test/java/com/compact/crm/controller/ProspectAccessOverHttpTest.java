package com.compact.crm.controller;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The admin-only rule over a REAL servlet container. MockMvc does not perform
 * the container's error dispatch, which can turn a 403 into a 401 - and the
 * frontend treats a 401 as an expired session and signs the user out.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProspectAccessOverHttpTest extends ProspectTestSupport {

    @LocalServerPort
    private int port;

    private HttpResponse<String> send(String method, String path, String authorization) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, method.equals("GET")
                        ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString("{}"))
                .header("Content-Type", "application/json");
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void aSignedInNonAdmin_gets403_notAnExpiredSession() throws Exception {

        for (String[] call : List.of(
                new String[]{"GET", "/api/prospects"},
                new String[]{"GET", "/api/prospects/summary"},
                new String[]{"GET", "/api/prospects/export"},
                new String[]{"POST", "/api/prospects/import/analyze"},
                new String[]{"POST", "/api/prospects/1/convert"})) {

            for (var other : List.of(manager)) {
                HttpResponse<String> response = send(call[0], call[1], bearer(other));
                assertThat(response.statusCode()).as("%s %s", call[0], call[1]).isEqualTo(403);
                assertThat(response.body()).contains("You do not have permission");
            }

            assertThat(send(call[0], call[1], null).statusCode()).as("anonymous %s", call[1]).isEqualTo(401);
        }

        assertThat(send("GET", "/api/prospects/summary", bearer(admin)).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/prospects/summary", bearer(staff)).statusCode()).isEqualTo(200);
    }
}

package ru.handoff.security;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import ru.handoff.exception.ApiErrorResponse;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestCorrelationFilterTest {

    private final RequestCorrelationFilter filter = new RequestCorrelationFilter();

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void generatesUuidWhenHeaderAbsentAndClearsMdcAfterChain() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/ping");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> mdcInsideChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) ->
                mdcInsideChain.set(MDC.get(RequestCorrelationFilter.MDC_REQUEST_ID_KEY)));

        String responseHeader = response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER);
        assertThat(responseHeader).isNotBlank();
        assertThat(UUID.fromString(responseHeader)).isNotNull();
        assertThat(mdcInsideChain.get()).isEqualTo(responseHeader);
        assertThat(MDC.get(RequestCorrelationFilter.MDC_REQUEST_ID_KEY)).isNull();
    }

    @Test
    void acceptsValidIncomingRequestIdHeader() throws ServletException, IOException {
        String incoming = "req_2026.12-ABC_01";
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/ping");
        request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, incoming);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> mdcInsideChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) ->
                mdcInsideChain.set(MDC.get(RequestCorrelationFilter.MDC_REQUEST_ID_KEY)));

        assertThat(response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER)).isEqualTo(incoming);
        assertThat(mdcInsideChain.get()).isEqualTo(incoming);
        assertThat(MDC.get(RequestCorrelationFilter.MDC_REQUEST_ID_KEY)).isNull();
    }

    @Test
    void rejectsUnsafeOrMalformedRequestIdValuesAndGeneratesFreshUuid() throws ServletException, IOException {
        String[] invalidValues = {
                "",
                "   ",
                "abc\r\nX-Injected: 1",
                "abc\nX-Injected: 1",
                "valid-prefix with-space",
                " leading-space",
                "<script>alert(1)</script>",
                "a".repeat(65)
        };

        for (String invalid : invalidValues) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/ping");
            request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, invalid);
            MockHttpServletResponse response = new MockHttpServletResponse();

            filter.doFilter(request, response, new MockFilterChain());

            String generated = response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER);
            assertThat(generated).isNotBlank().isNotEqualTo(invalid);
            assertThat(UUID.fromString(generated)).isNotNull();
            assertThat(MDC.get(RequestCorrelationFilter.MDC_REQUEST_ID_KEY)).isNull();
        }
    }

    @Test
    void clearsMdcWhenDownstreamThrowsException() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/ping");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> {
            assertThat(MDC.get(RequestCorrelationFilter.MDC_REQUEST_ID_KEY)).isNotBlank();
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(MDC.get(RequestCorrelationFilter.MDC_REQUEST_ID_KEY)).isNull();
    }

    @Test
    void apiErrorResponseIncludesMdcRequestIdWhenPresentAndOmitsWhenAbsent() {
        ApiErrorResponse withoutMdc = ApiErrorResponse.of(HttpStatus.BAD_REQUEST, "Bad", "/api/v1/test");
        assertThat(withoutMdc.requestId()).isNull();

        MDC.put(RequestCorrelationFilter.MDC_REQUEST_ID_KEY, "trace-123");
        ApiErrorResponse withMdc = ApiErrorResponse.of(
                HttpStatus.BAD_REQUEST, "Bad", "/api/v1/test", Map.of("field", "invalid"));
        assertThat(withMdc.requestId()).isEqualTo("trace-123");
    }
}

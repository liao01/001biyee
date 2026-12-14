package com.jiawa.lyw.bookingreference.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.bookingreference.application.BookingReferenceSearchGateway;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;
import com.jiawa.lyw.bookingreference.domain.ProviderUnavailableException;
import com.jiawa.lyw.config.BookingReferenceProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 对配置供应商的最小 HTTP 适配器，不保留或记录原始供应商响应。 */
public final class HttpBookingReferenceSearchGateway implements BookingReferenceSearchGateway {
    private static final Set<String> ITEM_FIELDS = Set.of(
            "type", "title", "summary", "placeName", "startAt", "endAt", "sourceUpdatedAt",
            "referencePrice", "currency", "externalUrl"
    );

    private final BookingReferenceProperties properties;
    private final ObjectMapper json;
    private final RestClient restClient;

    public HttpBookingReferenceSearchGateway(BookingReferenceProperties properties) {
        this(properties, new ObjectMapper().findAndRegisterModules());
    }

    HttpBookingReferenceSearchGateway(BookingReferenceProperties properties, ObjectMapper json) {
        this.properties = properties;
        this.json = json.copy().findAndRegisterModules();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.connectTimeout());
        factory.setReadTimeout(properties.responseTimeout());
        this.restClient = RestClient.builder()
                .baseUrl(stripTrailingSlash(properties.providerBaseUrl().toString()))
                .requestFactory(factory)
                .build();
    }

    @Override
    public List<BookingReferenceModels.CandidateDraft> search(BookingReferenceModels.SearchQuery query) {
        if (query == null || query.limit() > properties.maxResults()) {
            throw new ProviderUnavailableException();
        }
        byte[] request = request(query);
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                RawResponse response = restClient.post()
                        .uri("/v1/booking-references/search")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.providerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(request)
                        .exchange((ignored, value) -> new RawResponse(
                                value.getStatusCode().value(), readBounded(value.getBody(), properties.maxResponseBytes())
                        ));
                if (response.status() >= 200 && response.status() < 300) {
                    return parse(response.body(), query);
                }
                if (attempt == 1) {
                    throw new ProviderUnavailableException();
                }
            } catch (ProviderUnavailableException exception) {
                throw exception;
            } catch (RestClientException exception) {
                if (attempt == 1) {
                    throw new ProviderUnavailableException();
                }
            } catch (RuntimeException exception) {
                throw new ProviderUnavailableException();
            }
        }
        throw new ProviderUnavailableException();
    }

    private byte[] request(BookingReferenceModels.SearchQuery query) {
        try {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("type", query.type().name());
            value.put("origin", query.origin());
            value.put("destination", query.destination());
            value.put("startDate", query.startDate().toString());
            value.put("endDate", query.endDate() == null ? null : query.endDate().toString());
            value.put("limit", query.limit());
            byte[] result = json.writeValueAsBytes(value);
            if (result.length > properties.maxResponseBytes()) {
                throw new ProviderUnavailableException();
            }
            return result;
        } catch (IOException exception) {
            throw new ProviderUnavailableException();
        }
    }

    private List<BookingReferenceModels.CandidateDraft> parse(
            byte[] body,
            BookingReferenceModels.SearchQuery query
    ) {
        try {
            JsonNode root = json.readTree(body);
            JsonNode items = root == null ? null : root.get("items");
            if (items == null || !items.isArray() || items.size() > properties.maxResults()) {
                throw new ProviderUnavailableException();
            }
            List<BookingReferenceModels.CandidateDraft> result = new ArrayList<>();
            for (JsonNode item : items) {
                verifyFields(item);
                BookingReferenceModels.ReferenceType type = BookingReferenceModels.ReferenceType.valueOf(required(item, "type"));
                if (type != query.type()) {
                    throw new ProviderUnavailableException();
                }
                result.add(new BookingReferenceModels.CandidateDraft(
                        type, required(item, "title"), optional(item, "summary"), optional(item, "placeName"),
                        instant(item, "startAt", false), instant(item, "endAt", false),
                        BookingReferenceModels.SourceKind.EXTERNAL, properties.providerSourceName(),
                        instant(item, "sourceUpdatedAt", true), price(item, "referencePrice"), optional(item, "currency"),
                        url(item, "externalUrl")
                ));
            }
            return List.copyOf(result);
        } catch (ProviderUnavailableException exception) {
            throw exception;
        } catch (RuntimeException | IOException exception) {
            throw new ProviderUnavailableException();
        }
    }

    private static void verifyFields(JsonNode item) {
        if (item == null || !item.isObject()) {
            throw new ProviderUnavailableException();
        }
        Iterator<String> fields = item.fieldNames();
        while (fields.hasNext()) {
            if (!ITEM_FIELDS.contains(fields.next())) {
                throw new ProviderUnavailableException();
            }
        }
    }

    private static String required(JsonNode item, String field) {
        String value = optional(item, field);
        if (value == null) {
            throw new ProviderUnavailableException();
        }
        return value;
    }

    private static String optional(JsonNode item, String field) {
        JsonNode value = item.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new ProviderUnavailableException();
        }
        return value.textValue();
    }

    private static Instant instant(JsonNode item, String field, boolean required) {
        String value = required ? required(item, field) : optional(item, field);
        try {
            return value == null ? null : Instant.parse(value);
        } catch (RuntimeException exception) {
            throw new ProviderUnavailableException();
        }
    }

    private static BigDecimal price(JsonNode item, String field) {
        JsonNode value = item.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isNumber()) {
            throw new ProviderUnavailableException();
        }
        return value.decimalValue();
    }

    private static URI url(JsonNode item, String field) {
        String value = optional(item, field);
        try {
            return value == null ? null : URI.create(value);
        } catch (RuntimeException exception) {
            throw new ProviderUnavailableException();
        }
    }

    private static byte[] readBounded(InputStream input, int maximum) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(maximum, 8192));
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) >= 0) {
            total += read;
            if (total > maximum) {
                throw new IOException("response exceeds configured limit");
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private record RawResponse(int status, byte[] body) {
    }
}

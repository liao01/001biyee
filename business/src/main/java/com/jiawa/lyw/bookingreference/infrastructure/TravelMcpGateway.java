package com.jiawa.lyw.bookingreference.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.bookingreference.application.BookingReferenceSearchGateway;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.*;
import com.jiawa.lyw.bookingreference.domain.ProviderUnavailableException;
import com.jiawa.lyw.config.BookingReferenceProperties;
import java.nio.file.Path;
import java.nio.file.Files;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 仅允许固定的只读工具。访问凭据与对应服务地址绑定，禁止重试计费请求。 */
public final class TravelMcpGateway implements BookingReferenceSearchGateway {
    private static final String HOTEL_URL = "https://mcp.rollinggo.cn/mcp";
    private static final String TRANSPORT_URL = "https://ai.variflight.com/servers/tripmatch/mcp";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ObjectMapper TRANSPORT_JSON = new ObjectMapper()
            .enable(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_SINGLE_QUOTES)
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final String hotelKey;
    private final String transportKey;
    private final Path quotaDirectory;
    private final Clock clock;
    private final BookingReferenceProperties settings;
    private final RestClient client;

    public TravelMcpGateway(BookingReferenceProperties settings, String hotelKey, String transportKey,
                            Path quotaDirectory, Clock clock) {
        this.settings = settings;
        this.hotelKey = hotelKey;
        this.transportKey = transportKey;
        this.quotaDirectory = quotaDirectory;
        this.clock = clock;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(settings.connectTimeout());
        factory.setReadTimeout(settings.responseTimeout());
        client = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public List<CandidateDraft> search(SearchQuery query) {
        try {
            if (query.limit() > settings.maxResults()) throw new ProviderUnavailableException();
            boolean hotel = query.type() == ReferenceType.HOTEL;
            if ((hotel ? hotelKey : transportKey).isBlank()) throw new ProviderUnavailableException();
            var request = request(query);
            if (!hotel) reserveTransportCall();
            var post = client.post().uri(hotel ? HOTEL_URL : TRANSPORT_URL)
                    .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                    .contentType(MediaType.APPLICATION_JSON);
            if (hotel) post.header("Authorization", "Bearer " + hotelKey);
            else post.header("X-API-Key", transportKey);
            byte[] bytes = post.body(request).exchange((ignored, response) -> {
                if (!response.getStatusCode().is2xxSuccessful()) throw new ProviderUnavailableException();
                return response.getBody().readNBytes(settings.maxResponseBytes() + 1);
            });
            if (bytes == null || bytes.length > settings.maxResponseBytes()) throw new ProviderUnavailableException();
            return parse(query, new String(bytes, StandardCharsets.UTF_8));
        } catch (Exception failure) {
            throw new ProviderUnavailableException();
        }
    }

    // Redis 允许淘汰缓存。用共享持久目录的原子创建记录额度，重启、并发与超时均不退还。
    void reserveTransportCall() throws java.io.IOException {
        if (quotaDirectory == null) throw new ProviderUnavailableException();
        var day = clock.instant().atZone(ZoneId.of("Asia/Shanghai")).toLocalDate();
        for (int slot = 1; slot <= 10; slot++) {
            try {
                Files.createFile(quotaDirectory.resolve(day + "-" + slot));
                return;
            } catch (java.nio.file.FileAlreadyExistsException occupied) {
                // 其他请求已占用该名额。
            }
        }
        throw new ProviderUnavailableException();
    }

    static Map<String, Object> request(SearchQuery query) {
        String date = query.startDate().toString();
        String destination = query.destination();
        String name;
        Map<String, Object> args;
        switch (query.type()) {
            case HOTEL -> {
                name = "searchHotels";
                args = Map.of("originQuery", destination + "酒店", "place", destination, "placeType", "城市",
                        "checkInParam", Map.of("checkInDate", date, "stayNights", nights(query)), "size", query.limit());
            }
            case TRAIN -> {
                name = "searchTrainTickets";
                args = Map.of("from_city", query.origin(), "to_city", destination, "date", date);
            }
            case FLIGHT -> {
                name = "getFlightPriceByCities";
                args = Map.of("dep_city", iata(query.origin()), "arr_city", iata(destination), "dep_date", date);
            }
            default -> throw new ProviderUnavailableException();
        }
        return Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/call", "params", Map.of("name", name, "arguments", args));
    }

    private static long nights(SearchQuery query) {
        return query.endDate() == null ? 1 : Math.max(1, ChronoUnit.DAYS.between(query.startDate(), query.endDate()));
    }

    private static String iata(String city) {
        String code = switch (city.replaceFirst("市$", "")) {
            case "北京" -> "BJS";
            case "上海" -> "SHA";
            case "广州" -> "CAN";
            case "深圳" -> "SZX";
            case "成都" -> "CTU";
            case "杭州" -> "HGH";
            case "重庆" -> "CKG";
            case "西安" -> "SIA";
            default -> city.toUpperCase(java.util.Locale.ROOT);
        };
        if (!code.matches("[A-Z]{3}")) throw new ProviderUnavailableException();
        return code;
    }

    List<CandidateDraft> parse(SearchQuery query, String body) throws java.io.IOException {
        String json = body.strip();
        if (!json.startsWith("{")) {
            json = json.lines().filter(line -> line.startsWith("data:"))
                    .map(line -> line.substring(5).strip()).filter(line -> line.startsWith("{"))
                    .findFirst().orElseThrow(ProviderUnavailableException::new);
        }
        JsonNode envelope = JSON.readTree(json);
        JsonNode result = envelope.path("result");
        if (envelope.hasNonNull("error") || result.path("isError").asBoolean()) throw new ProviderUnavailableException();
        JsonNode data = result.path("structuredContent");
        if (!data.isContainerNode()) {
            String text = result.path("content").path(0).path("text").asText().strip();
            data = query.type() == ReferenceType.HOTEL ? JSON.readTree(text) : transportPayload(query.type(), text);
        }
        if (data.path("success").isBoolean() && !data.path("success").asBoolean()) throw new ProviderUnavailableException();
        JsonNode rows = switch (query.type()) {
            case HOTEL -> data.path("hotelInformationList");
            case TRAIN -> array(data, "trains");
            case FLIGHT -> array(data, "flights");
        };
        if (!rows.isArray()) throw new ProviderUnavailableException();
        List<CandidateDraft> items = new ArrayList<>();
        for (JsonNode row : rows) {
            CandidateDraft item = query.type() == ReferenceType.HOTEL ? hotel(query, row) : transport(query, row);
            if (item != null) items.add(item);
            if (items.size() == query.limit()) break;
        }
        if (items.isEmpty() && !rows.isEmpty()) throw new ProviderUnavailableException();
        return items;
    }

    // Tripmatch 的 MCP 文本使用 Python 字典字面量，仅转换引号外的标量，不执行表达式。
    private static JsonNode transportPayload(ReferenceType type, String text) throws java.io.IOException {
        String prefix = type == ReferenceType.TRAIN ? "Train tickets:" : "Flight prices:";
        if (!text.startsWith(prefix)) return JSON.readTree(text);
        StringBuilder out = new StringBuilder();
        char quote = 0;
        for (int i = prefix.length(); i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                out.append(c);
                if (c == '\\' && i + 1 < text.length()) out.append(text.charAt(++i));
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
                out.append(c);
            } else if (text.startsWith("None", i)) {
                out.append("null");
                i += 3;
            } else if (text.startsWith("True", i) || text.startsWith("False", i)) {
                out.append(Character.toLowerCase(c));
            } else out.append(c);
        }
        return TRANSPORT_JSON.readTree(out.toString());
    }

    private static JsonNode array(JsonNode data, String field) {
        JsonNode value = data;
        for (int i = 0; i < 2 && value.has("data"); i++) {
            int code = value.path("code").asInt(200);
            if (code != 200 && code != 0) throw new ProviderUnavailableException();
            value = value.path("data");
        }
        return value.isArray() ? value : value.path(field);
    }

    private CandidateDraft hotel(SearchQuery query, JsonNode row) {
        String name = row.path("name").asText("").strip();
        if (name.isEmpty()) return null;
        JsonNode offer = row.path("price");
        BigDecimal amount = offer.path("hasPrice").asBoolean() ? price(offer.path("lowestPrice")) : null;
        String summary = query.startDate() + " 入住 · " + nights(query) + " 晚"
                + (amount == null ? " · 暂无报价" : " · 总价起") + " " + row.path("address").asText("");
        return new CandidateDraft(query.type(), name, summary, name, null, null, SourceKind.EXTERNAL,
                "道旅", clock.instant(), amount, amount == null ? null : offer.path("currency").asText(), null);
    }

    private CandidateDraft transport(SearchQuery query, JsonNode row) {
        boolean train = query.type() == ReferenceType.TRAIN;
        String number = row.path(train ? "trainNumber" : "flightno").asText("");
        if (number.isBlank()) return null;
        BigDecimal amount = fare(row);
        String from = row.path(train ? "fromStation" : "depaptcname").asText(query.origin());
        String to = row.path(train ? "toStation" : "arraptcname").asText(query.destination());
        String depart = row.path(train ? "fromTime" : "flightdeptimeplan").asText("");
        String arrive = row.path(train ? "toTime" : "flightarrtimeplan").asText("");
        String times = depart.isBlank() || arrive.isBlank() ? "" : " · " + depart + " → " + arrive;
        String summary = query.startDate() + times + (amount == null ? " · 暂无参考价" : " · 参考票价起");
        return new CandidateDraft(query.type(), number + " " + from + " → " + to, summary, to, null, null,
                SourceKind.EXTERNAL, "飞友", clock.instant(), amount, amount == null ? null : "CNY", null);
    }

    private static BigDecimal fare(JsonNode row) {
        if (!"CNY".equalsIgnoreCase(row.path("currency").asText("CNY"))) return null;
        BigDecimal lowest = null;
        for (String field : List.of("price", "ticketPrice", "minPrice", "flightprice", "cabinPrice")) {
            BigDecimal value = price(row.path(field));
            if (value != null && value.signum() > 0 && (lowest == null || value.compareTo(lowest) < 0)) lowest = value;
        }
        for (String field : List.of("cabins", "cabin", "prices", "seats", "seatList", "cabinList", "priceList")) {
            if (!row.path(field).isArray()) continue;
            for (JsonNode item : row.path(field)) {
                BigDecimal value = fare(item);
                if (value != null && (lowest == null || value.compareTo(lowest) < 0)) lowest = value;
            }
        }
        return lowest;
    }

    private static BigDecimal price(JsonNode node) {
        String text = node.asText("");
        return text.matches("[0-9]{1,10}(\\.[0-9]{1,2})?") ? new BigDecimal(text) : null;
    }
}

package com.jiawa.lyw.bookingreference.infrastructure;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.*;
import com.jiawa.lyw.bookingreference.domain.ProviderUnavailableException;
import com.jiawa.lyw.config.BookingReferenceProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;

import java.time.Clock;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.*;


class TravelMcpGatewayTests {

    private final TravelMcpGateway gateway = new TravelMcpGateway(
            new BookingReferenceProperties(null, null, null, null, null, null, null, null, 262144, 20),
            "", "fake", null, Clock.systemUTC());
    private final LocalDate day = LocalDate.of(2030, 1, 1);
    private final SearchQuery hotel = new SearchQuery(ReferenceType.HOTEL, 1, null, "北京", day, day, 1);

    @Test
    void hotelQuoteIsForWholeStayAndOnlyApprovedFieldsReachTheCandidate() throws Exception {
        assertThat(TravelMcpGateway.request(hotel).toString()).contains("stayNights=1", "searchHotels").doesNotContain("targetDayId");
        var items = gateway.parse(hotel, """
                {"result":{"structuredContent":{"success":true,"hotelInformationList":[
                {"name":"测试酒店","bookingUrl":"https://example.invalid","price":{"hasPrice":true,"lowestPrice":300.0,"currency":"CNY"}},
                {"name":"其他酒店"}]}}}
                """);
        assertThat(items).hasSize(1);
        assertThat(items.get(0).referencePrice()).isEqualByComparingTo("300");
        assertThat(items.get(0).externalUrl()).isNull();
        assertThat(items.get(0).summary()).contains("1 晚");
    }

    @Test
    void textContentAndMissingPriceDoNotCreateZeroQuotes() throws Exception {
        var items = gateway.parse(hotel, """
                event: message
                data: {"result":{"content":[{"text":"{\\"hotelInformationList\\":[{\\"name\\":\\"测试酒店\\"}]}"}]}}
                """);
        assertThat(items.get(0).referencePrice()).isNull();
    }

    @Test
    void disabledProviderAndExhaustedQuotaMakeNoRequests() {
        assertThatThrownBy(() -> gateway.search(hotel)).isInstanceOf(ProviderUnavailableException.class);

        var flight = new SearchQuery(ReferenceType.FLIGHT, 1, "北京", "上海", day, null, 1);
        assertThat(TravelMcpGateway.request(flight).toString()).contains("dep_city=BJS","arr_city=SHA");
        assertThatThrownBy(() -> gateway.search(flight)).isInstanceOf(ProviderUnavailableException.class);
    }

    @Test
    void concurrentCallsShareTenSlotsAcrossRestarts(@TempDir Path dir) {
        var claims = java.util.stream.IntStream.range(0, 30).parallel().filter(i -> {
            var client = new TravelMcpGateway(
                    new BookingReferenceProperties(null, null, null, null, null, null, null, null, 262144, 20),
                    "", "fake", dir, Clock.fixed(java.time.Instant.EPOCH, java.time.ZoneOffset.UTC));
            try {
                client.reserveTransportCall();
                return true;
            } catch (Exception unavailable) {
                return false;
            }
        }).count();
        assertThat(claims).isEqualTo(10);
    }

    @Test
    void tripmatchPrefixedTextHandlesBothNestingLevelsAndNullableValues() throws Exception {
        var train = new SearchQuery(ReferenceType.TRAIN, 1, "北京", "上海", day, null, 1);
        var rows = gateway.parse(train, """
                {"result":{"content":[{"text":"Train tickets: {'code': 200, 'data': {'code': 0, 'data': [{'trainNumber':'G531','fromStation':'北京南','toStation':'上海虹桥','fromTime':'06:08','toTime':'12:04','price':None,'available':True}]}}"}]}}
                """);
        assertThat(rows.get(0).title()).isEqualTo("G531 北京南 → 上海虹桥");
        assertThat(rows.get(0).summary()).contains("06:08", "12:04");
        assertThat(rows.get(0).referencePrice()).isNull();
        var flight = new SearchQuery(ReferenceType.FLIGHT, 1, "北京", "上海", day, null, 1);
        var flights = gateway.parse(flight, """
                {"result":{"content":[{"text":"Flight prices: {'code': 200, 'data': [{'flightno':'MU5160','depaptcname':'北京首都','arraptcname':'上海虹桥','genericNameZh':None,'tax':'50','cabins':[{'price':680},{'price':'460'}],'test':False}] }"}]}}
                """);
        assertThat(flights.get(0).title()).isEqualTo("MU5160 北京首都 → 上海虹桥");
        assertThat(flights.get(0).referencePrice()).isEqualByComparingTo("460");
        assertThat(flights.get(0).currency()).isEqualTo("CNY");
        assertThatThrownBy(() -> gateway.parse(flight, """
                {"result":{"content":[{"text":"Flight prices: {'code': 403, 'data': []}"}]}}
                """)).isInstanceOf(ProviderUnavailableException.class);
    }

    @Test
    void errorsAndUnexpectedRowsAreUnavailable() {
        var train = new SearchQuery(ReferenceType.TRAIN, 1, "北京", "上海", day, null, 1);
        assertThat(TravelMcpGateway.request(train).toString()).contains("from_city=北京","searchTrainTickets");
        for (String response : new String[]{"{\"result\":{\"isError\":true}}",
                "{\"result\":{\"structuredContent\":{\"trains\":[{}]}}}"}) {
            assertThatThrownBy(() -> gateway.parse(train, response)).isInstanceOf(ProviderUnavailableException.class);
        }
    }
}

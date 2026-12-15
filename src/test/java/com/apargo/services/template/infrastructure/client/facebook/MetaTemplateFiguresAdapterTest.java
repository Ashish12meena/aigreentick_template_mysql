package com.apargo.services.template.infrastructure.client.facebook;

import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort.Click;
import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort.Day;
import com.apargo.services.template.application.port.out.MetaTemplateFiguresPort.Figures;
import com.apargo.services.template.common.exception.ExternalServiceException;
import com.apargo.services.template.infrastructure.config.properties.FacebookClientProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Meta's {@code template_analytics} over real HTTP, answers shaped as Meta's documentation shows them. */
class MetaTemplateFiguresAdapterTest {

    private static final LocalDate FROM = LocalDate.parse("2026-12-10");
    private static final LocalDate TO = LocalDate.parse("2026-12-12");
    private static final ZoneId UTC = ZoneId.of("UTC");

    private final Deque<String> answers = new ArrayDeque<>();
    private final List<String> requests = new ArrayList<>();
    private volatile String authorization;
    private volatile int status = 200;
    private HttpServer server;
    private MetaTemplateFiguresAdapter adapter;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().toASCIIString());
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            byte[] bytes = answers.remove().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        FacebookClientProperties properties = new FacebookClientProperties();
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.setApiVersion("v23.0");
        adapter = new MetaTemplateFiguresAdapter(WebClient.create(), properties);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void asksForOneTemplatePerDayInTheWabasZoneWithTheMetaToken() {
        answers.add("{'data':[]}".replace('\'', '"'));

        Figures figures = fetch(UTC);

        assertThat(requests).containsExactly("GET /v23.0/100200300/template_analytics?start=2026-12-10&end=2026-12-12"
                + "&granularity=DAILY&metric_types=SENT,DELIVERED,READ,CLICKED,COST&template_ids=%5B777%5D"
                + "&use_waba_timezone=true");
        assertThat(authorization).isEqualTo("Bearer meta-token");
        assertThat(figures.days()).isEmpty();
        assertThat(figures.timezone()).isNull();
    }

    @Test
    void readsClicksAndCostAndLeavesMissingNumbersNull() {
        answers.add(json("""
                {'data':[{'granularity':'DAILY','product_type':'cloud_api','waba_timezone':'Asia/Kolkata','data_points':[
                  {'template_id':'777','start':'2026-12-10','end':'2026-12-11','sent':10,'delivered':9,'read':5,
                   'clicked':[{'type':'quick_reply_button','button_content':'Stop','count':2},
                              {'type':'url_button','button_content':'Shop','count':4},
                              {'type':'unique_url_button','button_content':'Shop','count':3}],
                   'cost':[{'type':'amount_spent','value':1.35},{'type':'cost_per_delivered','value':0.15},
                           {'type':'cost_per_url_button_click'}]},
                  {'template_id':'777','start':'2026-12-11','end':'2026-12-12','sent':1}]}],
                 'paging':{'cursors':{'before':'MAZDZD','after':'MjQZD'}}}"""));

        Figures figures = fetch(UTC);

        assertThat(requests).hasSize(1); // cursors without "next" is the last page
        assertThat(figures.timezone()).isEqualTo("Asia/Kolkata");
        Day first = figures.days().get(0);
        assertThat(first.clicks()).containsExactly(new Click("quick_reply_button", "Stop", 2),
                new Click("url_button", "Shop", 4), new Click("unique_url_button", "Shop", 3));
        assertThat(first.amountSpent()).isEqualByComparingTo("1.35");
        assertThat(figures.days().get(1))
                .isEqualTo(new Day(LocalDate.parse("2026-12-11"), 1L, null, null, List.of(), null));
    }

    @Test
    void epochStartsAreReadInTheWabasZoneElseTheFallback() {
        // 2026-12-09T18:30Z is midnight of the 10th in Kolkata.
        String point = "{'data':[{%s'data_points':[{'start':1796841000,'sent':3}]}]}";
        answers.add(json(point.formatted("'waba_timezone':'Asia/Kolkata',")));
        answers.add(json(point.formatted("")));
        answers.add(json(point.formatted("")));

        assertThat(fetch(UTC).days()).extracting(Day::date).containsExactly(FROM);
        assertThat(fetch(ZoneId.of("Asia/Kolkata")).days()).extracting(Day::date).containsExactly(FROM);
        assertThat(fetch(UTC).days()).as("the 9th in UTC: outside the period").isEmpty();
    }

    @Test
    void followsNextPagesAndAddsUpOneDayReportedTwice() {
        answers.add(json("{'data':[{'data_points':[{'start':'2026-12-10','sent':3,'cost':[{'type':'amount_spent','value':1}]}]}],"
                + "'paging':{'cursors':{'after':'abc'},'next':'https://graph.facebook.com/x'}}"));
        answers.add(json("{'data':[{'data_points':[{'start':'2026-12-10','sent':4,'read':1}]}]}"));

        Figures figures = fetch(UTC);

        assertThat(requests.get(1)).endsWith("&after=abc");
        assertThat(figures.days()).singleElement().satisfies(d -> {
            assertThat(d.sent()).isEqualTo(7);
            assertThat(d.read()).isEqualTo(1);
            assertThat(d.delivered()).isNull();
            assertThat(d.amountSpent()).isEqualByComparingTo("1");
        });
    }

    @Test
    void metasErrorKeepsItsWordsAndNeverTheToken() {
        status = 400;
        answers.add(json("{'error':{'code':100,'message':'Template analytics is not enabled'}}"));

        assertThatThrownBy(() -> fetch(UTC)).isInstanceOf(ExternalServiceException.class)
                .hasMessage("Meta did not give the template's figures: Template analytics is not enabled")
                .hasMessageNotContaining("meta-token");
    }

    @Test
    void noAnswerIsADependencyFailure() {
        server.stop(0);
        assertThatThrownBy(() -> fetch(UTC)).isInstanceOf(ExternalServiceException.class)
                .hasMessage("No answer from Meta for the template's figures");
    }

    private Figures fetch(ZoneId fallback) {
        return adapter.fetch("100200300", "meta-token", "777", FROM, TO, fallback);
    }

    private static String json(String text) {
        return text.replace('\'', '"');
    }
}

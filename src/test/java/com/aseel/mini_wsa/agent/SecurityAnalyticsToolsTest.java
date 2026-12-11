package com.aseel.mini_wsa.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.aseel.mini_wsa.dto.DataTimeRange;
import com.aseel.mini_wsa.dto.SamplesResponse;
import com.aseel.mini_wsa.dto.SummaryResponse;
import com.aseel.mini_wsa.model.Action;
import com.aseel.mini_wsa.model.AttackCategory;
import com.aseel.mini_wsa.service.EventSamplesService;
import com.aseel.mini_wsa.service.EventStatisticsService;

class SecurityAnalyticsToolsTest {

    private EventStatisticsService statistics;
    private EventSamplesService samples;
    private SecurityAnalyticsTools tools;

    @BeforeEach
    void setUp() {
        statistics = mock(EventStatisticsService.class);
        samples = mock(EventSamplesService.class);
        tools = new SecurityAnalyticsTools(statistics, samples );
    }

    @Test
    void getSummaryParsesIsoTimestampsAndDelegates() {
        SummaryResponse expected = new SummaryResponse();
        Instant from = Instant.parse("2026-11-07T00:00:00Z");
        Instant to = Instant.parse("2026-11-07T12:00:00Z");
        when(statistics.summary(42, from, to)).thenReturn(expected);

        SummaryResponse actual = tools.getSummary(42, "2026-11-07T00:00:00Z", "2026-11-07T12:00:00Z");

        assertSame(expected, actual);
    }

    @Test
    void getSummaryPassesNullConfigIdForAllConfigurations() {
        tools.getSummary(null, "2026-11-07T00:00:00Z", "2026-11-07T12:00:00Z");

        verify(statistics).summary(null,
                Instant.parse("2026-11-07T00:00:00Z"), Instant.parse("2026-11-07T12:00:00Z"));
    }

    @Test
    void getSummaryRejectsNonIsoTimestampWithMessageForTheModel() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> tools.getSummary(null, "yesterday", "2026-11-07T12:00:00Z"));

        assertTrue(error.getMessage().contains("Invalid from value 'yesterday'"), error.getMessage());
        assertTrue(error.getMessage().contains("ISO-8601"), error.getMessage());
        verify(statistics, never()).summary(any(), any(), any());
    }

    @Test
    void getSummaryRejectsMissingTimestamp() {
        IllegalArgumentException nullTo = assertThrows(IllegalArgumentException.class,
                () -> tools.getSummary(null, "2026-11-07T00:00:00Z", null));
        IllegalArgumentException blankFrom = assertThrows(IllegalArgumentException.class,
                () -> tools.getSummary(null, " ", "2026-11-07T12:00:00Z"));

        assertTrue(nullTo.getMessage().startsWith("Missing to"), nullTo.getMessage());
        assertTrue(blankFrom.getMessage().startsWith("Missing from"), blankFrom.getMessage());
        verify(statistics, never()).summary(any(), any(), any());
    }

    @Test
    void getDataTimeRangeDelegates() {
        DataTimeRange expected = new DataTimeRange(
                Instant.parse("2026-11-01T00:00:00Z"), Instant.parse("2026-11-02T00:00:00Z"), 7);
        when(statistics.dataTimeRange(42)).thenReturn(expected);

        assertEquals(expected, tools.getDataTimeRange(42));
    }

    @Test
    void getSamplesParsesTimestampsPassesFiltersAndDelegates() {
        SamplesResponse expected = new SamplesResponse(List.of(), 0, 5, 15);
        Instant from = Instant.parse("2026-11-07T00:00:00Z");
        Instant to = Instant.parse("2026-11-07T12:00:00Z");
        when(samples.samples(42, from, to, AttackCategory.XSS, Action.DENY, 5, 15)).thenReturn(expected);

        SamplesResponse actual = tools.getSamples(42, "2026-11-07T00:00:00Z", "2026-11-07T12:00:00Z",
                AttackCategory.XSS, Action.DENY, 5, 15);

        assertSame(expected, actual);
    }

    @Test
    void getSamplesUsesDefaultsWhenOptionalArgumentsOmitted() {
        tools.getSamples(null, null, null, null, null, null, null);

        verify(samples).samples(null, null, null, null, null, 10, 0);
    }

    @Test
    void getSamplesTreatsBlankTimestampsAsNoBound() {
        tools.getSamples(null, " ", "", null, null, null, null);

        verify(samples).samples(null, null, null, null, null, 10, 0);
    }

    @Test
    void getSamplesAcceptsOnlyOneBound() {
        tools.getSamples(null, "2026-11-07T00:00:00Z", null, null, null, null, null);

        verify(samples).samples(null, Instant.parse("2026-11-07T00:00:00Z"), null, null, null, 10, 0);
    }

    @ParameterizedTest
    @CsvSource({
            "0, 1",
            "-5, 1",
            "1, 1",
            "20, 20",
            "21, 20",
            "1000, 20"
    })
    void getSamplesClampsLimitToAllowedRange(int requested, int expected) {
        tools.getSamples(null, null, null, null, null, requested, null);

        verify(samples).samples(null, null, null, null, null, expected, 0);
    }

    @Test
    void getSamplesRejectsNonIsoTimestampWithMessageForTheModel() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> tools.getSamples(null, "2026-11-07T00:00:00Z", "tomorrow", null, null, null, null));

        assertTrue(error.getMessage().contains("Invalid to value 'tomorrow'"), error.getMessage());
        assertTrue(error.getMessage().contains("ISO-8601"), error.getMessage());
        verify(samples, never()).samples(any(), any(), any(), any(), any(), anyInt(), anyInt());
    }
}

package com.jiawa.lyw.travelogue.application;

import com.jiawa.lyw.itineraryexecution.domain.ExecutionComparison;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.HashSet;
import java.util.ArrayList;

/** Minimal fact projection permitted to cross the travelogue generation boundary. */
public record TravelogueInput(List<Day> days) {
    public TravelogueInput {
        days = List.copyOf(days);
    }

    public record Day(LocalDate date, long plannedStops, long actualVisits, List<String> reviewedExperiences) {
        public Day {
            reviewedExperiences = List.copyOf(reviewedExperiences);
        }

        public Day(LocalDate date, long plannedStops, long actualVisits) {
            this(date, plannedStops, actualVisits, List.of());
        }
    }

    public record SelectedVisit(long visitId, String publicDescription) {
    }

    public static TravelogueInput from(ExecutionComparison.Result comparison) {
        Map<LocalDate, long[]> counts = new TreeMap<>();
        comparison.planned().forEach(stop -> counts.computeIfAbsent(stop.date(), ignored -> new long[2])[0]++);
        comparison.actual().forEach(visit -> counts.computeIfAbsent(visit.localDate(), ignored -> new long[2])[1]++);
        return new TravelogueInput(counts.entrySet().stream()
                .map(entry -> new Day(entry.getKey(), entry.getValue()[0], entry.getValue()[1]))
                .toList());
    }

    public static TravelogueInput reviewed(ExecutionComparison.Result comparison, List<SelectedVisit> selected) {
        if (comparison == null || selected == null || selected.isEmpty() || selected.size() > 100) {
            throw new IllegalArgumentException("请选择要生成游记的实际到访");
        }
        Map<Long, LocalDate> visitDates = new java.util.HashMap<>();
        comparison.actual().forEach(visit -> visitDates.put(visit.id(), visit.localDate()));
        Map<LocalDate, List<String>> descriptions = new TreeMap<>();
        var seen = new HashSet<Long>();
        for (SelectedVisit selection : selected) {
            if (selection == null || !seen.add(selection.visitId()) || !visitDates.containsKey(selection.visitId())) {
                throw new IllegalArgumentException("到访选择无效");
            }
            String text = selection.publicDescription() == null ? "" : selection.publicDescription().strip();
            if (text.isEmpty() || text.length() > 500 || text.chars().anyMatch(Character::isISOControl)
                    || text.matches("(?s).*[-+]?[0-9]{1,3}[.][0-9]{3,}[ \\t]*[,，][ \\t]*[-+]?[0-9]{1,3}[.][0-9]{3,}.*")) {
                throw new IllegalArgumentException("请使用不含精确坐标的公开描述");
            }
            descriptions.computeIfAbsent(visitDates.get(selection.visitId()), ignored -> new ArrayList<>()).add(text);
        }
        return new TravelogueInput(from(comparison).days().stream()
                .map(day -> new Day(day.date(), day.plannedStops(), day.actualVisits(),
                        descriptions.getOrDefault(day.date(), List.of())))
                .toList());
    }
}

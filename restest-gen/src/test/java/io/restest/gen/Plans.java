package io.restest.gen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

final class Plans {

    private Plans() {
    }

    static Campaign onlyPushing() {
        return pushing(Campaign.WHOLE);
    }

    static Campaign neverPushing() {
        return pushing(0);
    }

    static Campaign onlySequences() {
        return new Campaign(List.of(new Campaign.PlannedStrategy("sequences", 100, List.of(
                new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.ENUM)),
                new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.EXAMPLE)),
                new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.RANDOM))),
                false, true)), WhichOperations.everything());
    }

    static Campaign onlySequencesOfRandomValues() {
        return new Campaign(List.of(new Campaign.PlannedStrategy("sequences", 100, List.of(
                new Campaign.Entry.Single(new Campaign.Source.Builtin(Campaign.Builtin.RANDOM))),
                false, true)), WhichOperations.everything());
    }

    static Campaign pushing(int share) {
        Campaign shipped;
        try {
            shipped = Campaigns.shipped();
        } catch (IOException cannotRead) {
            throw new UncheckedIOException(cannotRead);
        }
        Campaign.PlannedStrategy ordinary = shipped.strategies().stream()
                .filter(way -> !way.pushesAtTheApi() && !way.mutatesAccepted()
                        && !way.sendsSequences())
                .findFirst().orElseThrow();
        Campaign.PlannedStrategy pushes = shipped.strategies().stream()
                .filter(Campaign.PlannedStrategy::pushesAtTheApi)
                .findFirst().orElseThrow();
        List<Campaign.PlannedStrategy> kept = new ArrayList<>();
        if (share < Campaign.WHOLE) {
            kept.add(new Campaign.PlannedStrategy(ordinary.name(), Campaign.WHOLE - share,
                    ordinary.sources()));
        }
        if (share > 0) {
            kept.add(new Campaign.PlannedStrategy(pushes.name(), share, pushes.sources()));
        }
        return new Campaign(kept, shipped.operations());
    }
}

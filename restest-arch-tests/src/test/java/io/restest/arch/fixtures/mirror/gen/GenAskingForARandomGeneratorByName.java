package io.restest.arch.fixtures.mirror.gen;

import java.util.function.Supplier;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;

public final class GenAskingForARandomGeneratorByName {

    public RandomGenerator byName(long seed) {
        return RandomGeneratorFactory.of("L64X128MixRandom").create(seed);
    }

    public RandomGenerator theDefaultOne() {
        return RandomGenerator.getDefault();
    }

    public RandomGenerator theShortWay(long seed) {
        return RandomGenerator.of("L64X128MixRandom").isDeprecated()
                ? null
                : RandomGenerator.of("L64X128MixRandom");
    }

    public RandomGenerator.SplittableGenerator aNestedKind() {
        return RandomGenerator.SplittableGenerator.of("L64X128MixRandom");
    }

    public Supplier<RandomGeneratorFactory<RandomGenerator>> deferred() {
        return RandomGeneratorFactory::getDefault;
    }
}

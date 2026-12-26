package io.restest.arch.fixtures.mirror.gen;

import java.util.SplittableRandom;
import java.util.random.RandomGenerator;
import java.util.random.RandomGeneratorFactory;

public final class GenBuildingItsOwnRandom {

    private final RandomGenerator random;

    public GenBuildingItsOwnRandom(long seed) {
        this.random = new SplittableRandom(seed);
    }

    public int pick(int howMany) {
        return random.nextInt(howMany);
    }

    public static RandomGenerator theBestOneThisRuntimeActuallyHas(long seed) {
        return RandomGeneratorFactory.all()
                .filter(RandomGeneratorFactory::isStatistical)
                .findFirst()
                .map(available -> available.create(seed))
                .orElseGet(() -> new SplittableRandom(seed));
    }
}

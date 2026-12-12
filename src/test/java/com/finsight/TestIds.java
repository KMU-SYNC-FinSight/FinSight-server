package com.finsight;

import java.util.concurrent.ThreadLocalRandom;

/**
 * 통합 테스트는 컨테이너 DB 하나를 같이 쓰므로, 테스트마다 겹치지 않는 ID를 쓴다.
 */
public final class TestIds {

    private TestIds() {
    }

    public static long next() {
        return ThreadLocalRandom.current().nextLong(1_000_000L, Long.MAX_VALUE / 2);
    }
}

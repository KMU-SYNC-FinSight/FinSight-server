package com.finsight.store;

import com.finsight.TestIds;
import com.finsight.TestcontainersConfiguration;
import com.finsight.global.exception.BusinessException;
import com.finsight.global.exception.ErrorCode;
import com.finsight.store.internal.domain.BusinessType;
import com.finsight.store.internal.domain.Store;
import com.finsight.store.internal.repository.StoreRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * store 모듈 공개 API({@link StoreQuery}) 통합 테스트.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class StoreModuleIntegrationTests {

    @Autowired
    StoreQuery storeQuery;

    @Autowired
    StoreRepository storeRepository;

    private long ownerId;
    private Store store;

    @BeforeEach
    void setUp() {
        ownerId = TestIds.next();
        store = storeRepository.save(Store.create(
                ownerId, "핀사이트 카페", BusinessType.CAFE, "서울시 성북구", 20, LocalDate.of(2024, 3, 1)));
    }

    @Test
    @DisplayName("본인 매장이면 매장 요약을 돌려준다")
    void getOwnedStoreReturnsSummary() {
        StoreSummary summary = storeQuery.getOwnedStore(ownerId, store.getId());

        assertThat(summary).isEqualTo(new StoreSummary(store.getId(), "핀사이트 카페"));
        assertThat(storeQuery.isOwnedBy(store.getId(), ownerId)).isTrue();
    }

    @Test
    @DisplayName("다른 사용자의 매장은 존재 여부를 숨기고 STORE_NOT_FOUND를 던진다")
    void getOwnedStoreHidesOthersStore() {
        long otherUserId = TestIds.next();

        assertThatThrownBy(() -> storeQuery.getOwnedStore(otherUserId, store.getId()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.STORE_NOT_FOUND);
        assertThat(storeQuery.isOwnedBy(store.getId(), otherUserId)).isFalse();
    }

    @Test
    @DisplayName("없는 매장이면 STORE_NOT_FOUND를 던진다")
    void getOwnedStoreThrowsWhenMissing() {
        assertThatThrownBy(() -> storeQuery.getOwnedStore(ownerId, TestIds.next()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.STORE_NOT_FOUND);
    }
}

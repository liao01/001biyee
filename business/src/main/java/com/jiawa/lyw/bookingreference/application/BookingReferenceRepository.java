package com.jiawa.lyw.bookingreference.application;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.ConfirmedReference;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.NewConfirmedReference;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 已确认预订参考的 MySQL 事实端口。 */
public interface BookingReferenceRepository {
    Optional<ConfirmedReference> findByConfirmationCommand(UUID commandId);

    List<ConfirmedReference> findByItinerary(long itineraryId);

    void insert(NewConfirmedReference reference);
}

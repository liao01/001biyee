package com.jiawa.lyw.bookingreference.application;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels;

import java.util.List;

/** 行程预订参考的公开应用边界。 */
public interface BookingReferenceApplicationService {
    BookingReferenceModels.SearchResponse search(
            long actorMemberId,
            long itineraryId,
            BookingReferenceModels.SearchQuery query
    );

    List<BookingReferenceModels.ConfirmedReference> list(long actorMemberId, long itineraryId);

    BookingReferenceModels.ConfirmationResult confirmExternal(
            long actorMemberId,
            long itineraryId,
            BookingReferenceModels.ConfirmExternal command
    );

    BookingReferenceModels.ConfirmationResult confirmManual(
            long actorMemberId,
            long itineraryId,
            BookingReferenceModels.ConfirmManual command
    );
}

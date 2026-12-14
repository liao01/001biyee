package com.jiawa.lyw.bookingreference.infrastructure;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface BookingReferenceMapper {
    void insert(BookingReferenceRows.ReferenceRow row);

    BookingReferenceRows.ReferenceRow findByConfirmationCommand(@Param("commandId") String commandId);

    List<BookingReferenceRows.ReferenceRow> findByItinerary(@Param("itineraryId") long itineraryId);
}

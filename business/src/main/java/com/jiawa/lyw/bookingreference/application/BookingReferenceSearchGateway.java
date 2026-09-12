package com.jiawa.lyw.bookingreference.application;

import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.CandidateDraft;
import com.jiawa.lyw.bookingreference.domain.BookingReferenceModels.SearchQuery;
import com.jiawa.lyw.bookingreference.domain.ProviderUnavailableException;

import java.util.List;

/** 外部供应商搜索的供应商无关端口。 */
public interface BookingReferenceSearchGateway {
    List<CandidateDraft> search(SearchQuery query) throws ProviderUnavailableException;
}

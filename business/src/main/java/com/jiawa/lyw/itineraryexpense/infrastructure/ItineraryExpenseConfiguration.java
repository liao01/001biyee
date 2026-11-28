package com.jiawa.lyw.itineraryexpense.infrastructure;

import com.jiawa.lyw.itinerary.application.ItineraryFinancialAccessApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import com.jiawa.lyw.itinerarycollaboration.application.ItineraryCollaborationApplicationService;
import com.jiawa.lyw.itineraryexpense.application.DefaultItineraryExpenseApplicationService;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
@MapperScan(basePackageClasses = ExpenseMapper.class, annotationClass = Mapper.class)
public class ItineraryExpenseConfiguration {
    @Bean
    DefaultItineraryExpenseApplicationService itineraryExpenseApplicationService(
            ItineraryFinancialAccessApplicationService access, ItineraryCollaborationApplicationService collaboration,
            ExpenseMapper mapper, ItineraryIdGenerator ids, Clock clock
    ) {
        return new DefaultItineraryExpenseApplicationService(access, collaboration,
                new MyBatisExpenseRepository(mapper), ids, clock);
    }
}

package com.jiawa.lyw.itineraryexecution.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jiawa.lyw.itinerary.application.ItineraryApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryFinancialAccessApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryIdGenerator;
import com.jiawa.lyw.itineraryexpense.application.ItineraryExpenseApplicationService;
import com.jiawa.lyw.itineraryexecution.application.DefaultItineraryExecutionApplicationService;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@MapperScan(basePackageClasses = ExecutionMapper.class, annotationClass = Mapper.class)
public class ItineraryExecutionConfiguration {
    @Bean
    DefaultItineraryExecutionApplicationService itineraryExecutionApplicationService(
            ItineraryApplicationService itineraries, ItineraryFinancialAccessApplicationService access,
            ItineraryExpenseApplicationService expenses, ExecutionMapper mapper, ItineraryIdGenerator ids,
            ObjectMapper json, java.time.Clock clock) {
        return new DefaultItineraryExecutionApplicationService(itineraries, access, expenses,
                new MyBatisExecutionRepository(mapper), ids, json, clock);
    }
}

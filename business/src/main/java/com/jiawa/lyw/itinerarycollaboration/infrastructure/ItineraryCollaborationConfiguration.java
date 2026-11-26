package com.jiawa.lyw.itinerarycollaboration.infrastructure;

import cn.hutool.core.util.IdUtil;
import com.jiawa.lyw.identity.application.MemberDirectoryApplicationService;
import com.jiawa.lyw.itinerary.application.ItineraryMemberAccessResolver;
import com.jiawa.lyw.itinerary.application.ItineraryOwnershipApplicationService;
import com.jiawa.lyw.itinerarycollaboration.application.CollaborationCommandHasher;
import com.jiawa.lyw.itinerarycollaboration.application.CollaborationRepository;
import com.jiawa.lyw.itinerarycollaboration.application.DefaultItineraryCollaborationApplicationService;
import com.jiawa.lyw.itinerarycollaboration.application.RepositoryBackedItineraryMemberAccessResolver;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
@MapperScan(basePackageClasses = CollaborationMapper.class, annotationClass = Mapper.class)
public class ItineraryCollaborationConfiguration {
    @Bean
    CollaborationRepository collaborationRepository(CollaborationMapper mapper) {
        return new MyBatisCollaborationRepository(mapper);
    }

    @Bean
    CollaborationCommandHasher collaborationCommandHasher() {
        return new CollaborationCommandHasher();
    }

    @Bean
    ItineraryMemberAccessResolver itineraryMemberAccessResolver(CollaborationRepository repository) {
        return new RepositoryBackedItineraryMemberAccessResolver(repository);
    }

    @Bean
    DefaultItineraryCollaborationApplicationService itineraryCollaborationApplicationService(
            CollaborationRepository repository,
            MemberDirectoryApplicationService directory,
            ItineraryOwnershipApplicationService ownership,
            CollaborationCommandHasher hasher,
            Clock clock
    ) {
        return new DefaultItineraryCollaborationApplicationService(
                repository, directory, ownership, IdUtil::getSnowflakeNextId, hasher, clock
        );
    }
}

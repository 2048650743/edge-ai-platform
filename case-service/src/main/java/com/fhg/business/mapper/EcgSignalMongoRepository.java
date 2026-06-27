package com.fhg.business.mapper;

import com.fhg.business.entity.EcgSignalDocument;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface EcgSignalMongoRepository extends MongoRepository<EcgSignalDocument, String> {

    Optional<EcgSignalDocument> findByRequestId(String requestId);

    void deleteByRequestId(String requestId);
}
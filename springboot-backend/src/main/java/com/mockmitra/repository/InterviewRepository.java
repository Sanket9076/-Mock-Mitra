package com.mockmitra.repository;

import com.mockmitra.model.Interview;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface InterviewRepository extends MongoRepository<Interview, String> {
    List<Interview> findByUsernameOrderByDateDesc(String username);
}

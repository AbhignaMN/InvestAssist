package com.investassist.repository;

import com.investassist.model.Opportunity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OpportunityRepository extends JpaRepository<Opportunity, String> {

    List<Opportunity> findAllByOrderByIdAsc();
}

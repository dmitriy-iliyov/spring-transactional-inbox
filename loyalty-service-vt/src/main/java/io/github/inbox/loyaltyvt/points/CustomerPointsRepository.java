package io.github.inbox.loyaltyvt.points;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerPointsRepository extends JpaRepository<CustomerPointsEntity, Long> {
}

package org.hansung.likelion14th.domain.event.repository;
import org.hansung.likelion14th.domain.event.entity.Event;
import org.springframework.data.jpa.repository.JpaRepository;
public interface EventRepository extends JpaRepository<Event, Long> {}

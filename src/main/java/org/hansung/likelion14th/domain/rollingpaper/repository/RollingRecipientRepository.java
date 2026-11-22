package org.hansung.likelion14th.domain.rollingpaper.repository;

import java.util.Collection;
import java.util.List;
import org.hansung.likelion14th.domain.member.entity.Member;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.entity.Part;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface RollingRecipientRepository extends Repository<Member, Long> {
    @Query("""
            select m from Member m
            where m.role in :roles
              and m.id <> :excludedId
              and (:part is null or m.part = :part)
              and m.displayName like :pattern escape '!'
            order by m.displayName asc, m.id asc
            """)
    List<Member> search(@Param("roles") Collection<MemberRole> roles,
                       @Param("excludedId") Long excludedId,
                       @Param("part") Part part,
                       @Param("pattern") String pattern);
}

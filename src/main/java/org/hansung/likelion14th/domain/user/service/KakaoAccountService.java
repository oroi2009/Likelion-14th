package org.hansung.likelion14th.domain.user.service;
import org.hansung.likelion14th.domain.user.entity.User;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class KakaoAccountService {
    private final UserRepository users;
    private final TransactionTemplate transaction;
    public KakaoAccountService(UserRepository users, PlatformTransactionManager manager) {
        this.users = users;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    public Long findOrCreate(String kakaoSubject) {
        try {
            return transaction.execute(status -> users.findByKakaoSubject(kakaoSubject)
                    .orElseGet(() -> users.saveAndFlush(User.create(kakaoSubject))).getId());
        } catch (DataIntegrityViolationException conflict) {
            // 실패한 트랜잭션을 끝낸 뒤 동시 요청이 저장한 계정을 새 트랜잭션에서 조회한다.
            return transaction.execute(status -> users.findByKakaoSubject(kakaoSubject)
                    .map(User::getId).orElseThrow(() -> conflict));
        }
    }
}

package com.album.last.merchant;

import com.album.last.auth.LoginUser;
import com.album.last.merchant.dto.MerchantApplicationRequest;
import com.album.last.merchant.dto.MerchantOnboardingRequest;
import com.album.last.merchant.vo.MerchantResponse;
import com.album.last.notification.service.NotificationService;
import com.album.last.notification.vo.NotificationResponse;
import com.album.last.user.UserEntity;
import com.album.last.user.UserRepository;
import com.album.last.user.UserRole;
import jakarta.transaction.Transactional;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
@AllArgsConstructor
public class MerchantService {

    private final MerchantRepository merchantRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final NotificationService notificationService;

    /**
     * 商家 PC 申请入驻。
     * 创建待审核商家账号和商家资料。
     */
    @Transactional
    public MerchantResponse apply(MerchantOnboardingRequest request) {
        com.album.last.auth.PasswordPolicy.validate(request.getPassword());
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "该账号已被使用"
            );
        }

        UserEntity user = new UserEntity();
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRole(UserRole.MERCHANT_APPLICANT);
        user.setEnabled(true);

        UserEntity savedUser;
        try { savedUser = userRepository.saveAndFlush(user); }
        catch (org.springframework.dao.DataIntegrityViolationException failure) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof java.sql.SQLException sql && (sql.getErrorCode() == 1062 || "23505".equals(sql.getSQLState())))
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "账号已存在，请更换账号", failure);
            }
            throw failure;
        }

        MerchantEntity merchant = new MerchantEntity();
        merchant.setUserId(savedUser.getId());
        merchant.setMerchantName(request.getMerchantName());
        merchant.setContactName(request.getContactName());
        merchant.setContactPhone(request.getContactPhone());
        merchant.setDescription(request.getDescription());
        merchant.setStatus(MerchantStatus.PENDING_REVIEW);

        MerchantEntity savedMerchant = merchantRepository.save(merchant);

        return MerchantResponse.from(savedMerchant);
    }

    /**
     * 商家申请人查看自己的审核状态。
     */
    public MerchantResponse getMyApplication(LoginUser loginUser) {
        checkApplicantRole(loginUser);

        MerchantEntity merchant = merchantRepository
                .findByUserId(loginUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "商家申请不存在"
                ));

        return MerchantResponse.from(merchant);
    }

    /**
     * 审核驳回后，商家申请人修改资料并重新提交。
     */
    @Transactional
    public MerchantResponse resubmit(
            LoginUser loginUser,
            MerchantApplicationRequest request
    ) {
        checkApplicantRole(loginUser);

        MerchantEntity merchant = merchantRepository
                .findByUserId(loginUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "商家申请不存在"
                ));

        if (merchant.getStatus() != MerchantStatus.REJECTED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "当前状态不能重新提交"
            );
        }

        merchant.setMerchantName(request.getMerchantName());
        merchant.setContactName(request.getContactName());
        merchant.setContactPhone(request.getContactPhone());
        merchant.setDescription(request.getDescription());
        merchant.setStatus(MerchantStatus.PENDING_REVIEW);
        merchant.setRejectReason(null);
        merchant.setReviewedAt(null);

        MerchantEntity savedMerchant = merchantRepository.save(merchant);

        return MerchantResponse.from(savedMerchant);
    }

    /**
     * 管理员按状态查看商家。
     */
    public long countByStatus(MerchantStatus status) { return merchantRepository.countByStatus(status); }
    public List<MerchantResponse> listByStatus(MerchantStatus status, int page, int size) {
        return merchantRepository.findByStatusOrderByCreatedAtAsc(status, com.album.last.common.PageLimits.of(page, size)).stream().map(MerchantResponse::from).toList();
    }
    public List<MerchantResponse> listByStatus(MerchantStatus status) {
        return merchantRepository.findByStatusOrderByCreatedAtAsc(status)
                .stream()
                .map(MerchantResponse::from)
                .toList();
    }

    /**
     * 管理员审核通过。
     */
    @Transactional
    public MerchantResponse approve(Long merchantId) {
        MerchantEntity merchant = getPendingMerchant(merchantId);

        UserEntity user = userRepository.findById(merchant.getUserId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "商家账号不存在"
                ));

        merchant.setStatus(MerchantStatus.ACTIVE);
        merchant.setRejectReason(null);
        merchant.setReviewedAt(LocalDateTime.now());

        MerchantEntity savedMerchant = merchantRepository.save(merchant);
        notificationService.createMerchantActivationNotice(
                user.getId(),
                savedMerchant.getMerchantName()
        );

        return MerchantResponse.from(savedMerchant);
    }

    /**
     * 商家申请人查询管理员审核通过后产生的待确认启用通知。
     */
    public NotificationResponse getActivationNotice(LoginUser loginUser) {
        checkApplicantRole(loginUser);

        MerchantEntity merchant = merchantRepository
                .findByUserId(loginUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "商家申请不存在"
                ));

        if (merchant.getStatus() != MerchantStatus.ACTIVE) {
            return null;
        }

        return notificationService
                .findMerchantActivationNotice(loginUser.getId())
                .orElse(null);
    }

    /**
     * 商家确认启用后，才真正升级为 MERCHANT 角色。
     */
    @Transactional
    public void activate(LoginUser loginUser) {
        checkApplicantRole(loginUser);

        MerchantEntity merchant = merchantRepository
                .findByUserId(loginUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "商家申请不存在"
                ));

        if (merchant.getStatus() != MerchantStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "商家申请尚未审核通过，不能启用"
            );
        }

        UserEntity user = userRepository.findById(loginUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "商家账号不存在"
                ));

        notificationService.confirmMerchantActivation(loginUser.getId());
        user.setRole(UserRole.MERCHANT);
        userRepository.save(user);
    }

    /**
     * 管理员驳回。
     */
    @Transactional
    public MerchantResponse reject(Long merchantId, String reason) {
        MerchantEntity merchant = getPendingMerchant(merchantId);

        merchant.setStatus(MerchantStatus.REJECTED);
        merchant.setRejectReason(reason);
        merchant.setReviewedAt(LocalDateTime.now());

        MerchantEntity savedMerchant = merchantRepository.save(merchant);

        return MerchantResponse.from(savedMerchant);
    }

    private void checkApplicantRole(LoginUser loginUser) {
        if (loginUser.getRole() != UserRole.MERCHANT_APPLICANT) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "当前账号不是待审核商家账号"
            );
        }
    }

    private MerchantEntity getPendingMerchant(Long merchantId) {
        MerchantEntity merchant = merchantRepository.findByIdForUpdate(merchantId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "商家申请不存在"
                ));

        if (merchant.getStatus() != MerchantStatus.PENDING_REVIEW) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "该商家申请当前不能审核"
            );
        }

        return merchant;
    }

    /**
     * 正式商家查看自己的商家资料。
     */
    public MerchantResponse getMyMerchant(LoginUser loginUser) {
        MerchantEntity merchant = merchantRepository
                .findByUserId(loginUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "商家资料不存在"
                ));

        if (merchant.getStatus() != MerchantStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "商家当前不是正常经营状态"
            );
        }

        return MerchantResponse.from(merchant);
    }
}

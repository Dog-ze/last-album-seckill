package com.album.last.activity.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import com.album.last.album.AlbumStatus;
import com.album.last.activity.dto.ActivitySaveRequest;
import com.album.last.activity.dto.ActivityPublishRequest;
import com.album.last.activity.vo.ActivityResponse;
import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.merchant.MerchantStatus;
import jakarta.transaction.Transactional;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
@Slf4j
@AllArgsConstructor
public class ActivityService {

    private static final int PAYMENT_TIMEOUT_MINUTES = com.album.last.common.PaymentPolicy.TIMEOUT_MINUTES;

    private final ActivityRepository activityRepository;
    private final AlbumRepository albumRepository;
    private final MerchantRepository merchantRepository;
    private final ActivityStockService activityStockService;

    /**
     * 商家创建活动。
     * @param loginUser
     * @param request
     * @return
     */
    @Transactional
    public ActivityResponse create(
            LoginUser loginUser,
            ActivitySaveRequest request
    ) {
        MerchantEntity merchant = getActiveMerchant(loginUser);
        validateActivityRequest(request);
        getApprovedMyAlbum(merchant.getId(), request.getAlbumId());

        ActivityEntity activity = new ActivityEntity();
        activity.setMerchantId(merchant.getId());
        applyRequest(activity, request);
        activity.setAvailableStock(request.getTotalStock());
        activity.setStatus(ActivityStatus.DRAFT);

        return toResponse(activityRepository.save(activity));
    }

    /**
     * 商家查看自己创建的活动列表。
     * @param loginUser
     * @return
     */
    public List<ActivityResponse> listMyActivities(LoginUser loginUser) {
        MerchantEntity merchant = getActiveMerchant(loginUser);

        return activityRepository
                .findByMerchantIdOrderByCreatedAtDesc(merchant.getId())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * 商家修改自己创建的活动。
     * @param loginUser
     * @param activityId
     * @param request
     * @return
     */
    @Transactional
    public ActivityResponse update(
            LoginUser loginUser,
            Long activityId,
            ActivitySaveRequest request
    ) {
        MerchantEntity merchant = getActiveMerchant(loginUser);
        ActivityEntity activity = getMyActivity(merchant.getId(), activityId);

        if (activity.getStatus() != ActivityStatus.DRAFT
                && activity.getStatus() != ActivityStatus.REJECTED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "当前状态不能修改活动"
            );
        }

        validateActivityRequest(request);
        getApprovedMyAlbum(merchant.getId(), request.getAlbumId());

        applyRequest(activity, request);
        activity.setAvailableStock(request.getTotalStock());

        return toResponse(activityRepository.save(activity));
    }

    /**
     * 商家提交活动审核。
     * @param loginUser
     * @param activityId
     * @return
     */
    @Transactional
    public ActivityResponse submitForReview(
            LoginUser loginUser,
            Long activityId
    ) {
        MerchantEntity merchant = getActiveMerchant(loginUser);
        ActivityEntity activity = getMyActivity(merchant.getId(), activityId);

        if (activity.getStatus() != ActivityStatus.DRAFT
                && activity.getStatus() != ActivityStatus.REJECTED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "当前状态不能提交审核"
            );
        }

        activity.setStatus(ActivityStatus.PENDING_REVIEW);
        activity.setRejectReason(null);
        activity.setReviewedAt(null);

        return toResponse(activityRepository.save(activity));
    }

    /**
     * 管理员查看指定状态的活动列表。
     * @param status
     * @return
     */
    public List<ActivityResponse> listByStatus(ActivityStatus status, int page, int size) {
        return toResponses(activityRepository.findByStatusOrderByCreatedAtAsc(status, com.album.last.common.PageLimits.of(page, size)));
    }
    public List<ActivityResponse> listMyActivities(LoginUser user, int page, int size) {
        var merchant = getActiveMerchant(user);
        return toResponses(activityRepository.findByMerchantIdOrderByCreatedAtDesc(merchant.getId(), com.album.last.common.PageLimits.of(page, size)));
    }
    private List<ActivityResponse> toResponses(List<ActivityEntity> rows) {
        var ids = rows.stream().filter(a -> a.getStatus() == ActivityStatus.PUBLISHED || a.getStatus() == ActivityStatus.FINISHED).map(ActivityEntity::getId).toList();
        java.util.Map<Long, Integer> values;
        try { values = activityStockService.getAvailableStocks(ids); }
        catch (org.springframework.dao.DataAccessException failure) { log.warn("Batch stock read unavailable", failure); values = java.util.Map.of(); }
        final var stocks = values;
        return rows.stream().map(a -> {
            Integer stock = (a.getStatus() == ActivityStatus.PUBLISHED || a.getStatus() == ActivityStatus.FINISHED) ? stocks.get(a.getId()) : a.getTotalStock();
            if (stock != null && (stock < 0 || a.getTotalStock() == null || stock > a.getTotalStock())) stock = null;
            return ActivityResponse.from(a, stock);
        }).toList();
    }
    public List<ActivityResponse> listByStatus(ActivityStatus status) {
        return activityRepository
                .findByStatusOrderByCreatedAtAsc(status)
                .stream()
                .map(this::toResponse)
                .toList();
    }


    /**
     * 管理员审核通过活动。
     * @param activityId
     * @return
     */
    @Transactional
    public ActivityResponse approve(Long activityId) {
        ActivityEntity activity = getPendingReviewActivity(activityId);

        activity.setStatus(ActivityStatus.APPROVED);
        activity.setRejectReason(null);
        activity.setReviewedAt(LocalDateTime.now());

        return toResponse(activityRepository.save(activity));
    }

    /**
     * 管理员审核驳回活动。
     * @param activityId
     * @param reason
     * @return
     */
    @Transactional
    public ActivityResponse reject(Long activityId, String reason) {
        ActivityEntity activity = getPendingReviewActivity(activityId);

        activity.setStatus(ActivityStatus.REJECTED);
        activity.setRejectReason(reason.trim());
        activity.setReviewedAt(LocalDateTime.now());

        return toResponse(activityRepository.save(activity));
    }

    /**
     * 商家发布活动。
     * @param loginUser
     * @param activityId
     * @return
     */
    @Transactional
    public ActivityResponse publish(
            LoginUser loginUser,
            Long activityId,
            ActivityPublishRequest request
    ) {
        MerchantEntity merchant = getActiveMerchant(loginUser);
        ActivityEntity activity = activityRepository.findByIdForUpdate(activityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "活动不存在"));
        if (!activity.getMerchantId().equals(merchant.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权操作该活动");
        }

        if (activity.getStatus() != ActivityStatus.APPROVED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "只有审核通过的活动才能发布"
            );
        }

        LocalDateTime now = LocalDateTime.now();
        if (request == null || request.getSaleStartTime() == null || request.getSaleEndTime() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写开售时间和结束时间");
        }
        if (!request.getSaleStartTime().isAfter(now)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "开售时间必须晚于当前时间"
            );
        }

        if (!request.getSaleEndTime().isAfter(request.getSaleStartTime())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "结束时间必须晚于开售时间");
        }
        getApprovedMyAlbum(merchant.getId(), activity.getAlbumId());

        activity.setSaleStartTime(request.getSaleStartTime());
        activity.setSaleEndTime(request.getSaleEndTime());
        activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setPublishedAt(now);
        activity.setAvailableStock(activity.getTotalStock());

        ActivityEntity savedActivity = activityRepository.save(activity);

        activityStockService.initializeStock(
                savedActivity.getId(),
                savedActivity.getTotalStock()
        );

        return toResponse(savedActivity);
    }

    /** 返回展示库存，不使用数据库中的初始库存冒充实时库存。 */
    private ActivityResponse toResponse(ActivityEntity activity) {
        boolean published = activity.getPublishedAt() != null
                || activity.getStatus() == ActivityStatus.PUBLISHED
                || activity.getStatus() == ActivityStatus.FINISHED;
        if (!published) {
            return ActivityResponse.from(activity, activity.getTotalStock());
        }

        Integer displayStock = null;
        try {
            Integer stock = activityStockService.getAvailableStock(activity.getId());
            if (stock != null && stock >= 0 && activity.getTotalStock() != null
                    && stock <= activity.getTotalStock()) {
                displayStock = stock;
            } else {
                log.warn("活动库存数值异常，activityId={}, stock={}, totalStock={}",
                        activity.getId(), stock, activity.getTotalStock());
            }
        } catch (DataAccessException | ResponseStatusException exception) {
            log.warn("活动展示库存读取失败，activityId={}, reason={}",
                    activity.getId(), exception.getMessage());
        }
        return ActivityResponse.from(activity, displayStock);
    }

    /**
     * 将请求参数应用到活动实体中。
     * @param activity
     * @param request
     */
    private void applyRequest(
            ActivityEntity activity,
            ActivitySaveRequest request
    ) {
        activity.setAlbumId(request.getAlbumId());
        activity.setName(request.getName().trim());
        activity.setPrice(request.getPrice());
        activity.setTotalStock(request.getTotalStock());
        activity.setPurchaseLimit(1);
        activity.setPaymentTimeoutMinutes(PAYMENT_TIMEOUT_MINUTES);
        activity.setSaleStartTime(null);
        activity.setSaleEndTime(null);
    }

    /**
     * 验证活动请求参数的合法性。
     * @param request
     */
    private void validateActivityRequest(ActivitySaveRequest request) {
        var price = request.getPrice();
        if (price == null || price.signum() <= 0 || price.compareTo(new java.math.BigDecimal("99999999.99")) > 0
                || price.stripTrailingZeros().scale() > 2)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "价格范围为0.01至99999999.99，最多2位小数");
        if (!Integer.valueOf(1).equals(request.getPurchaseLimit())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "每人限购数量固定为1");
        }
        if (request.getPurchaseLimit() > request.getTotalStock()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "每人限购数量不能大于总库存"
            );
        }
    }

    /**
     * 获取当前登录用户对应的商家资料，并检查商家是否处于正常经营状态。
     * @param loginUser
     * @return
     */
    private MerchantEntity getActiveMerchant(LoginUser loginUser) {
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

        return merchant;
    }

    /**
     * 获取指定商家的指定专辑，并检查专辑是否处于审核通过状态。
     * @param merchantId
     * @param albumId
     * @return
     */
    private AlbumEntity getApprovedMyAlbum(
            Long merchantId,
            Long albumId
    ) {
        AlbumEntity album = albumRepository.findById(albumId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "专辑不存在"
                ));

        if (!album.getMerchantId().equals(merchantId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权使用其他商家的专辑创建活动"
            );
        }

        if (album.getStatus() != AlbumStatus.APPROVED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "只有审核通过的专辑才能创建活动"
            );
        }

        return album;
    }

    /**
     * 获取指定商家的指定活动，并检查活动是否属于该商家。
     * @param merchantId
     * @param activityId
     * @return
     */
    private ActivityEntity getMyActivity(
            Long merchantId,
            Long activityId
    ) {
        ActivityEntity activity = activityRepository.findByIdForUpdate(activityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "活动不存在"));

        if (!activity.getMerchantId().equals(merchantId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "无权操作该活动"
            );
        }

        return activity;
    }

    /**
     * 获取指定活动，并检查活动是否处于待审核状态。
     * @param activityId
     * @return
     */
    private ActivityEntity getPendingReviewActivity(Long activityId) {
        ActivityEntity activity = activityRepository.findByIdForUpdate(activityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "活动不存在"));

        if (activity.getStatus() != ActivityStatus.PENDING_REVIEW) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "只有待审核活动可以执行审核操作"
            );
        }

        return activity;
    }

    /**
     * 获取指定活动，如果不存在则抛出异常。
     * @param activityId
     * @return
     */
    private ActivityEntity getActivity(Long activityId) {
        return activityRepository.findById(activityId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "活动不存在"
                ));
    }
}

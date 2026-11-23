package com.album.last.activity;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface FanActivityListRepository
        extends Repository<ActivityEntity, Long> {

    /**
     * 分页查询粉丝端可以看到的活动。
     *
     * 查询规则：
     * 1. 活动必须已发布；
     * 2. 活动结束时间必须晚于当前时间；
     * 3. 可以根据活动名称、专辑名称、歌手名称搜索；
     * 4. 按开售时间升序排列；
     * 5. 开售时间相同时，按活动编号升序排列。
     */
    @Query(
            value = """
                    select activity
                    from ActivityEntity activity, AlbumEntity album
                    where activity.albumId = album.id
                      and activity.status = :status
                      and activity.saleEndTime > :now
                      and (
                          :keyword = ''
                          or lower(activity.name) like lower(concat('%', :keyword, '%'))
                          or lower(album.name) like lower(concat('%', :keyword, '%'))
                          or lower(album.artistName) like lower(concat('%', :keyword, '%'))
                      )
                    order by activity.saleStartTime asc, activity.id asc
                    """,
            countQuery = """
                    select count(activity)
                    from ActivityEntity activity, AlbumEntity album
                    where activity.albumId = album.id
                      and activity.status = :status
                      and activity.saleEndTime > :now
                      and (
                          :keyword = ''
                          or lower(activity.name) like lower(concat('%', :keyword, '%'))
                          or lower(album.name) like lower(concat('%', :keyword, '%'))
                          or lower(album.artistName) like lower(concat('%', :keyword, '%'))
                      )
                    """
    )
    // 分页查询粉丝端可以看到的活动
    Page<ActivityEntity> searchPublishedActivities(
            @Param("status") ActivityStatus status,
            @Param("now") LocalDateTime now,
            @Param("keyword") String keyword,
            Pageable pageable
    );
}
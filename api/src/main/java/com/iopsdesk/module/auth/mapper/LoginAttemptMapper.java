package com.iopsdesk.module.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iopsdesk.module.auth.entity.LoginAttempt;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

public interface LoginAttemptMapper extends BaseMapper<LoginAttempt> {

    /**
     * 失败计数原子递增：一条 UPDATE 内完成「读旧值 → 加一 → 判定是否锁定」，
     * 避免先查后写导致并发失败次数丢失（B-02）。
     * <p>
     * 新计数表达式在 SET 两处各写一次（而不是依赖 MySQL "SET 从左到右求值"）：
     * SQL 标准下 RHS 读取的都是旧值，两个表达式算出的新 FAIL_COUNT 一致，
     * 因此 MySQL 与 Db2 for i 语义相同，无需方言替换。
     */
    @Update("UPDATE LOGIN_ATTEMPT SET "
            + "FAIL_COUNT = CASE WHEN LOCKED_UNTIL IS NOT NULL AND LOCKED_UNTIL <= #{now} THEN 1 "
            + "ELSE FAIL_COUNT + 1 END, "
            + "LOCKED_UNTIL = CASE WHEN "
            + "(CASE WHEN LOCKED_UNTIL IS NOT NULL AND LOCKED_UNTIL <= #{now} THEN 1 ELSE FAIL_COUNT + 1 END) "
            + ">= #{maxFailures} THEN #{lockUntil} ELSE NULL END, "
            + "UPDATE_TIME = #{now} "
            + "WHERE USERNAME = #{username}")
    int incrementFailure(@Param("username") String username,
                         @Param("now") LocalDateTime now,
                         @Param("maxFailures") int maxFailures,
                         @Param("lockUntil") LocalDateTime lockUntil);
}
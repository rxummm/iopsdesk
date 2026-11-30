package com.iopsdesk.module.auth.service;

import com.iopsdesk.module.auth.vo.LoginAttemptVO;

import java.util.List;

/** 登录失败计数 / 锁定的管理操作（只读列表 + 人工解锁）。 */
public interface LoginAttemptAdminService {

    /** 失败次数大于 0 的账号，已锁定的排在前面。 */
    List<LoginAttemptVO> list();

    /** 清除该用户名的失败计数与锁定；返回是否确实删除了记录。 */
    boolean unlock(String username);
}

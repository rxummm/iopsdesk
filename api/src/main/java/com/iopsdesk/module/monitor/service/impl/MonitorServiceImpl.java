package com.iopsdesk.module.monitor.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iopsdesk.module.monitor.entity.MonitorJob;
import com.iopsdesk.module.monitor.entity.MonitorMsg;
import com.iopsdesk.module.monitor.entity.MonitorPerf;
import com.iopsdesk.module.monitor.entity.MonitorSys;
import com.iopsdesk.module.monitor.mapper.MonitorJobMapper;
import com.iopsdesk.module.monitor.mapper.MonitorMsgMapper;
import com.iopsdesk.module.monitor.mapper.MonitorPerfMapper;
import com.iopsdesk.module.monitor.mapper.MonitorSysMapper;
import com.iopsdesk.module.monitor.service.MonitorService;
import com.iopsdesk.module.monitor.vo.MonitorJobVO;
import com.iopsdesk.module.monitor.vo.MonitorMsgVO;
import com.iopsdesk.module.monitor.vo.MonitorPerfVO;
import com.iopsdesk.module.monitor.vo.MonitorSysVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class MonitorServiceImpl implements MonitorService {

    /** 监控页只展示最近 200 条，避免日志表增长后一次拖全表。 */
    private static final int MONITOR_LIMIT = 200;

    private final MonitorJobMapper jobMapper;
    private final MonitorPerfMapper perfMapper;
    private final MonitorMsgMapper msgMapper;
    private final MonitorSysMapper sysMapper;

    @Override
    public List<MonitorJobVO> jobs() {
        return jobMapper.selectPage(new Page<>(1, MONITOR_LIMIT, false),
                        new LambdaQueryWrapper<MonitorJob>().orderByDesc(MonitorJob::getCreateTime))
                .getRecords().stream().map(e -> copy(e, MonitorJobVO.class)).toList();
    }

    @Override
    public List<MonitorPerfVO> performance() {
        return perfMapper.selectPage(new Page<>(1, MONITOR_LIMIT, false),
                        new LambdaQueryWrapper<MonitorPerf>().orderByDesc(MonitorPerf::getSampleTime))
                .getRecords().stream().map(e -> copy(e, MonitorPerfVO.class)).toList();
    }

    @Override
    public List<MonitorMsgVO> messages() {
        return msgMapper.selectPage(new Page<>(1, MONITOR_LIMIT, false),
                        new LambdaQueryWrapper<MonitorMsg>().orderByDesc(MonitorMsg::getCreateTime))
                .getRecords().stream().map(e -> copy(e, MonitorMsgVO.class)).toList();
    }

    @Override
    public List<MonitorSysVO> system() {
        return sysMapper.selectPage(new Page<>(1, MONITOR_LIMIT, false),
                        new LambdaQueryWrapper<MonitorSys>().orderByDesc(MonitorSys::getCollectTime))
                .getRecords().stream().map(e -> copy(e, MonitorSysVO.class)).toList();
    }

    private <T> T copy(Object source, Class<T> target) {
        T result;
        try {
            result = target.getDeclaredConstructor().newInstance();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        BeanUtils.copyProperties(source, result);
        return result;
    }
}

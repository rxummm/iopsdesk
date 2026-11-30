package com.iopsdesk.module.monitor.service;

import com.iopsdesk.module.monitor.vo.MonitorJobVO;
import com.iopsdesk.module.monitor.vo.MonitorMsgVO;
import com.iopsdesk.module.monitor.vo.MonitorPerfVO;
import com.iopsdesk.module.monitor.vo.MonitorSysVO;

import java.util.List;

public interface MonitorService {
    List<MonitorJobVO> jobs();

    List<MonitorPerfVO> performance();

    List<MonitorMsgVO> messages();

    List<MonitorSysVO> system();
}

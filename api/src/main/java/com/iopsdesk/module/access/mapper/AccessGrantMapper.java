package com.iopsdesk.module.access.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.iopsdesk.module.access.entity.AccessGrant;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AccessGrantMapper extends BaseMapper<AccessGrant> {
}

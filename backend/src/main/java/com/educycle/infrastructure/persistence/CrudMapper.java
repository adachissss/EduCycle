package com.educycle.infrastructure.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 单列主键实体的公共读写。MyBatis 的普通执行器在调用时即执行 SQL（包括生成键和唯一约束检查），
 * 无持久化上下文或脏检查。读取后修改必须显式写回；复合键不使用此接口。
 */
public interface CrudMapper<T> extends BaseMapper<T> {

    default Optional<T> findById(Long id) {
        return Optional.ofNullable(selectById(id));
    }

    default boolean existsById(Long id) {
        return selectById(id) != null;
    }

    default List<T> findAll() {
        return selectList(null);
    }

    default List<T> findAllById(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : selectByIds(ids);
    }

    default T save(T entity) {
        var table = TableInfoHelper.getTableInfo(entity.getClass());
        if (table.getPropertyValue(entity, table.getKeyProperty()) == null) {
            insert(entity);
        } else {
            updateById(entity);
        }
        return entity;
    }

    default T saveAndFlush(T entity) {
        return save(entity);
    }
}

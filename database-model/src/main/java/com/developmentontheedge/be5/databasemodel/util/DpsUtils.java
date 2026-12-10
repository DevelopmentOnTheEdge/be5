package com.developmentontheedge.be5.databasemodel.util;

import com.developmentontheedge.be5.database.util.SqlUtils;
import com.developmentontheedge.be5.util.TagList;
import com.developmentontheedge.beans.BeanInfoConstants;
import com.developmentontheedge.beans.DynamicProperty;
import com.developmentontheedge.beans.DynamicPropertySet;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class DpsUtils
{
    public static Map<String, Object> toLinkedHashMap(DynamicPropertySet dps)
    {
        Map<String, Object> map = new LinkedHashMap<>(dps.size());
        for (DynamicProperty property : dps)
        {
            map.put(property.getName(), property.getValue());
        }

        return map;
    }

    public static void setValueIfOneTag(DynamicPropertySet dps, List<String> propertyNames)
    {
        for (String name : propertyNames)
        {
            DynamicProperty property = dps.getProperty(name);
            Objects.requireNonNull(property);
            Object[] tags = TagList.normalize(property.getAttribute(BeanInfoConstants.TAG_LIST_ATTR));
            if (tags != null && tags.length == 1 && !property.isCanBeNull())
            {
                property.setValue(TagList.valueOf(tags[0]));
            }
        }
    }

    public static <T extends DynamicPropertySet> T setValues(T dps, DynamicPropertySet values)
    {
        for (DynamicProperty valueProperty : values)
        {
            DynamicProperty property = dps.getProperty(valueProperty.getName());
            if (property != null)
            {
                property.setValue(valueProperty.getValue());
            }
        }
        return dps;
    }

    public static <T extends DynamicPropertySet> T setValues(T dps, Map<String, ?> values)
    {
        for (Map.Entry<String, ?> entry : values.entrySet())
        {
            DynamicProperty property = dps.getProperty(entry.getKey());
            if (property != null && !property.isReadOnly() && isValueInTagsIfExistsTags(property, entry.getValue()))
            {
                dps.setValue(entry.getKey(), entry.getValue());
            }
        }
        return dps;
    }

    public static Object getTagName(DynamicProperty property, Object value)
    {
        return getTagName( property.getAttribute(BeanInfoConstants.TAG_LIST_ATTR), value );
    }

    public static Object getTagName(Object tagsObject, Object value)
    {
        Object[] tags = TagList.normalize(tagsObject);
        if (tags == null || value == null) return null;
        for (Object option : tags)
        {
            if (TagList.matches(option, value)) return option instanceof Object[] ? ((Object[]) option)[1] : option;
        }
        return null;
    }

    private static boolean isValueInTagsIfExistsTags(DynamicProperty property, Object value)
    {
        Object[] tags = TagList.normalize(property.getAttribute(BeanInfoConstants.TAG_LIST_ATTR));
        if (tags == null || value == null) return true;
        if (property.getBooleanAttribute(BeanInfoConstants.MULTIPLE_SELECTION_LIST) && value instanceof Object[])
        {
            return Arrays.stream((Object[]) value).allMatch(item -> isValueInTags(item, tags));
        }
        return isValueInTags(value, tags);
    }

    private static boolean isValueInTags(Object value, Object[] tags)
    {
        return Arrays.stream(tags).anyMatch(option -> TagList.matches(option, value));
    }

    public static <T extends DynamicPropertySet> T setValues(T dps, ResultSet resultSet)
    {
        try
        {
            ResultSetMetaData metaData = resultSet.getMetaData();
            for (int i = 1; i <= metaData.getColumnCount(); i++)
            {
                String name = metaData.getColumnName(i);

                DynamicProperty property = dps.getProperty(name);
                if (property != null)
                {
                    property.setValue(SqlUtils.getSqlValue(property.getType(), resultSet, i));
                }
            }
        }
        catch (SQLException e)
        {
            throw new RuntimeException(e);
        }

        return dps;
    }

    public static <V> V getOrDefault(Map<Object, V> values, Object key, V defaultValue)
    {
        V v;
        return ((v = values.get(key)) != null)
                ? v
                : defaultValue;
    }
}

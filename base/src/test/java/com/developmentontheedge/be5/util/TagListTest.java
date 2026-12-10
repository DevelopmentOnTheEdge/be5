package com.developmentontheedge.be5.util;

import com.developmentontheedge.beans.BeanInfoConstants;
import com.developmentontheedge.beans.DynamicProperty;
import com.developmentontheedge.beans.DynamicPropertySet;
import com.developmentontheedge.beans.DynamicPropertySetSupport;
import org.junit.Test;

import javax.json.JsonArray;
import java.util.AbstractMap.SimpleImmutableEntry;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class TagListTest
{
    @Test
    public void normalizesMixedOptionsInIterationOrder()
    {
        Map<String, Object> select2 = new LinkedHashMap<>();
        select2.put("id", false);
        select2.put("text", "No");
        Map<String, Object> group = Collections.singletonMap("children", Arrays.asList(select2, "other"));

        Object[] tags = TagList.normalize(Arrays.asList(Arrays.asList(";", "Semicolon"),
                new SimpleImmutableEntry<>(",", "Comma"), group, new int[]{1, 2}, null));

        assertArrayEquals(new Object[][]{{";", "Semicolon"}, {",", "Comma"}, {false, "No"}, {"other", "other"}, {1, 2}},
                tags);
        assertArrayEquals(new Object[]{3, 5}, TagList.normalize(new LinkedHashSet<>(Arrays.asList(3, 5))));
        assertArrayEquals(new Object[]{3, 5}, TagList.normalize(new int[]{3, 5}));

        Map<Integer, String> numericKeys = new TreeMap<>();
        numericKeys.put(3, "Three");
        numericKeys.put(5, "Five");
        assertArrayEquals(new Object[][]{{3, "Three"}, {5, "Five"}}, TagList.normalize(numericKeys));
    }

    @Test
    public void rendersJavaOptionsWithoutChangingTheProperty()
    {
        Map<String, String> option = new LinkedHashMap<>();
        option.put("key", "");
        option.put("value", "Automatic");
        DynamicPropertySet parameters = new DynamicPropertySetSupport();
        DynamicProperty property = new DynamicProperty("mode", String.class, "");
        Object tags = Collections.singletonList(option);
        property.setAttribute(BeanInfoConstants.TAG_LIST_ATTR, tags);
        parameters.add(property);

        JsonArray rendered = JsonUtils.form(parameters).getJsonObject("meta").getJsonObject("/mode").getJsonArray("tagList");
        assertEquals("", rendered.getJsonArray(0).getString(0));
        assertEquals("Automatic", rendered.getJsonArray(0).getString(1));
        assertSame(tags, property.getAttribute(BeanInfoConstants.TAG_LIST_ATTR));
    }
}

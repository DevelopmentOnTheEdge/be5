package com.developmentontheedge.be5.util;

import com.developmentontheedge.beans.BeanInfoConstants;
import com.developmentontheedge.beans.DynamicProperty;
import com.developmentontheedge.beans.DynamicPropertySet;
import com.developmentontheedge.beans.json.JsonFactory;

import javax.json.JsonObject;

import java.util.HashMap;
import java.util.Map;

public class JsonUtils
{
    public static Map<String, Object> getMapFromJson(String json)
    {
        if (json != null && !json.isEmpty())
        {
            return JsonFactory.jsonb.fromJson(json, new HashMap<String, Object>()
                    {
                    }.getClass().getGenericSuperclass());
        }
        else
        {
            return new HashMap<>();
        }
    }

    /** Serializes operation parameters with tag lists in the format expected by the form renderer. */
    public static JsonObject form(Object parameters)
    {
        if (parameters instanceof DynamicPropertySet)
        {
            parameters = prepareForm((DynamicPropertySet) parameters);
        }
        return JsonFactory.bean(parameters);
    }

    private static DynamicPropertySet prepareForm(DynamicPropertySet properties)
    {
        DynamicPropertySet copy = null;
        for (DynamicProperty property : properties)
        {
            Object originalTags = property.getAttribute(BeanInfoConstants.TAG_LIST_ATTR);
            Object tags = TagList.forSerialization(originalTags);
            Object originalValue = property.getValue();
            Object value = originalValue instanceof DynamicPropertySet
                    ? prepareForm((DynamicPropertySet) originalValue) : originalValue;
            if (tags != originalTags || value != originalValue)
            {
                if (copy == null) copy = (DynamicPropertySet) properties.clone();
                DynamicProperty target = copy.getProperty(property.getName());
                if (tags != originalTags) target.setAttribute(BeanInfoConstants.TAG_LIST_ATTR, tags);
                if (value != originalValue) target.setValue(value);
            }
        }
        return copy == null ? properties : copy;
    }
}

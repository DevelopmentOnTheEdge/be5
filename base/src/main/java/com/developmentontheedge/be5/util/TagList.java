package com.developmentontheedge.be5.util;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Converts option definitions to the scalar values and value/label pairs used by Be5. */
public final class TagList
{
    private static final String[] VALUE_KEYS = {"value", "id", "key", "code"};
    private static final String[] GROUP_KEYS = {"options", "choices", "items", "children"};
    private static final String[] LABEL_KEYS = {"label", "text", "title", "name", "displayName"};

    private TagList()
    {
    }

    /**
     * A null result means no supported tag list was supplied. An empty list offers no choices.
     * Scalar lists stay flat; when any entry has a label, every entry is returned as a pair.
     */
    public static Object[] normalize(Object tags)
    {
        if (tags == null) return null;
        if (!(tags instanceof Map) && !(tags instanceof Map.Entry) && !(tags instanceof Iterable)
                && !tags.getClass().isArray()) return null;

        List<Object> options = new ArrayList<>();
        addOptions(options, tags, Collections.newSetFromMap(new IdentityHashMap<>()));
        if (options.stream().noneMatch(Object[].class::isInstance)) return options.toArray();
        return options.stream().map(option -> option instanceof Object[] ? (Object[]) option : new Object[]{option, option})
                .toArray(Object[][]::new);
    }

    /** Retains legacy attribute types when the form serializer can already read them. */
    public static Object forSerialization(Object tags)
    {
        if (tags instanceof Object[][])
        {
            if (Arrays.stream((Object[][]) tags).allMatch(pair -> pair != null && pair.length >= 2
                    && isScalar(pair[0]) && isScalar(pair[1]))) return tags;
        }
        else if (tags instanceof Object[])
        {
            if (Arrays.stream((Object[]) tags).allMatch(TagList::isScalar)) return tags;
        }
        else if (tags instanceof Map)
        {
            Map<?, ?> map = (Map<?, ?>) tags;
            if (descriptor(map, false) == null && map.entrySet().stream().allMatch(e -> isScalar(e.getKey())
                    && isScalar(e.getValue()))) return tags;
        }
        return normalize(tags);
    }

    public static boolean matches(Object option, Object value)
    {
        return value != null && valueOf(option).toString().equals(value.toString());
    }

    public static Object valueOf(Object option)
    {
        return option instanceof Object[] ? ((Object[]) option)[0] : option;
    }

    private static void addOptions(List<Object> options, Object tags, Set<Object> groups)
    {
        if (tags instanceof Map)
        {
            addMap(options, (Map<?, ?>) tags, false, groups);
        }
        else if (tags instanceof Iterable)
        {
            for (Object option : (Iterable<?>) tags) addOption(options, option, groups);
        }
        else if (tags.getClass().isArray())
        {
            for (int i = 0; i < Array.getLength(tags); i++) addOption(options, Array.get(tags, i), groups);
        }
        else
        {
            addOption(options, tags, groups);
        }
    }

    private static void addOption(List<Object> options, Object option, Set<Object> groups)
    {
        if (option instanceof Map)
        {
            addMap(options, (Map<?, ?>) option, true, groups);
        }
        else if (option instanceof Map.Entry)
        {
            Map.Entry<?, ?> entry = (Map.Entry<?, ?>) option;
            addPair(options, entry.getKey(), label(entry.getValue()));
        }
        else if (option instanceof Iterable)
        {
            Iterator<?> pair = ((Iterable<?>) option).iterator();
            if (pair.hasNext())
            {
                Object value = pair.next();
                addPair(options, value, pair.hasNext() ? pair.next() : value);
            }
        }
        else if (option != null && option.getClass().isArray())
        {
            int length = Array.getLength(option);
            if (length > 0) addPair(options, Array.get(option, 0), length > 1 ? Array.get(option, 1) : null);
        }
        else if (option != null)
        {
            options.add(option);
        }
    }

    private static void addMap(List<Object> options, Map<?, ?> map, boolean nested, Set<Object> groups)
    {
        Object[] option = descriptor(map, nested);
        if (option != null)
        {
            options.add(option);
            return;
        }
        for (String name : GROUP_KEYS)
        {
            Object children = get(map, name);
            if (children != null && !isScalar(children) && (map.size() == 1 || firstScalar(map, LABEL_KEYS) != null))
            {
                if (groups.add(map))
                {
                    addOptions(options, children, groups);
                    groups.remove(map);
                }
                return;
            }
        }
        map.forEach((value, title) -> addPair(options, value, label(title)));
    }

    private static Object[] descriptor(Map<?, ?> map, boolean nested)
    {
        Object value = firstScalar(map, VALUE_KEYS);
        if (value == null) return null;
        Object title = firstScalar(map, LABEL_KEYS);
        if (title != null) return new Object[]{value, title};

        // Some option APIs use key (or id) for the submitted value and value for its label.
        Object key = firstScalar(map, "key", "id", "code");
        Object label = get(map, "value");
        if (key != null && isScalar(label)) return new Object[]{key, label};
        return nested && (map.size() == 1 || get(map, "disabled") != null) ? new Object[]{value, value} : null;
    }

    private static Object label(Object title)
    {
        if (!(title instanceof Map)) return title;
        return firstScalar((Map<?, ?>) title, LABEL_KEYS);
    }

    private static Object firstScalar(Map<?, ?> map, String... names)
    {
        for (String name : names)
        {
            Object value = get(map, name);
            if (isScalar(value)) return value;
        }
        return null;
    }

    private static Object get(Map<?, ?> map, String name)
    {
        try
        {
            return map.get(name);
        }
        catch (ClassCastException ignored)
        {
            return null;
        }
    }

    private static void addPair(List<Object> options, Object value, Object title)
    {
        if (isScalar(value)) options.add(new Object[]{value, isScalar(title) ? title : value});
    }

    private static boolean isScalar(Object value)
    {
        return value != null && !value.getClass().isArray() && !(value instanceof Iterable)
                && !(value instanceof Map) && !(value instanceof Map.Entry);
    }
}

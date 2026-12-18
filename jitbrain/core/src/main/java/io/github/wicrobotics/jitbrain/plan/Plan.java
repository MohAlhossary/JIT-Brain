package io.github.wicrobotics.jitbrain.plan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.wicrobotics.jitbrain.geometry.Point;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.util.Problem;

/** A script after it has been read and checked: everything a backend needs to run it. */
public final class Plan {
    /** The script file this came from. */
    public String file;
    /** Name shown on the Driver Station. */
    public String name;
    /** Group shown on the Driver Station, or null. */
    public String group;
    /** TeleOp to preselect when the autonomous ends, or null. */
    public String then;
    /** Where the robot is placed before PLAY. */
    public Pose start;
    public final Map<String, Point> points = new LinkedHashMap<>();
    public final Map<String, PathSpec> paths = new LinkedHashMap<>();
    /** The top-level {@code steps:} list, as one in-order block. */
    public Step root;
    /** Every step including blocks, parents before children, in file order. */
    public final List<Step> steps = new ArrayList<>();
    public final List<Problem> warnings = new ArrayList<>();

    public Step step(String id) {
        for (Step s : steps) if (s.id.equals(id)) return s;
        return null;
    }
}

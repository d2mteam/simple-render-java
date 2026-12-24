package com.simplerender.animation;

import java.util.List;

/** One animation of a model, for example "Walk". */
public record Clip(String name, List<Channel> channels) {

    /** Seconds until the last key. */
    public float duration() {
        float duration = 0;
        for (Channel channel : channels) {
            duration = Math.max(duration, channel.times()[channel.times().length - 1]);
        }
        return duration;
    }

    /** The place in the clip at a time on the clock: the clip repeats itself. */
    public float localTime(double seconds) {
        float duration = duration();
        if (duration <= 0) {
            return 0;
        }
        double time = seconds % duration;
        return (float) (time < 0 ? time + duration : time);
    }
}

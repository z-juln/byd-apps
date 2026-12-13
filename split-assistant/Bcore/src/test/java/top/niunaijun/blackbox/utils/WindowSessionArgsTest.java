package top.niunaijun.blackbox.utils;

import org.junit.Assert;
import org.junit.Test;

public class WindowSessionArgsTest {

    /** Stand-in for WindowManager.LayoutParams in JVM unit tests. */
    public static final class LayoutParamsMarker {
    }

    @Test
    public void rewriteReplacesVirtualUserAfterLayoutParams() {
        Object[] args = new Object[]{
                "window",
                new LayoutParamsMarker(),
                0,   // viewVisibility
                0,   // displayId — must stay 0
                0,   // virtual userId
                -9,  // requestedVisibleTypes — must stay
        };

        Integer previous = WindowSessionArgs.rewriteAddToDisplayAsUserId(args, 10);

        Assert.assertEquals(Integer.valueOf(0), previous);
        Assert.assertEquals(0, args[2]);
        Assert.assertEquals(0, args[3]);
        Assert.assertEquals(10, args[4]);
        Assert.assertEquals(-9, args[5]);
    }

    @Test
    public void rewriteLeavesMatchingHostUserUntouched() {
        Object[] args = new Object[]{
                "window",
                new LayoutParamsMarker(),
                4,
                0,
                10,
                -9,
        };

        Integer previous = WindowSessionArgs.rewriteAddToDisplayAsUserId(args, 10);

        Assert.assertEquals(Integer.valueOf(10), previous);
        Assert.assertEquals(10, args[4]);
        Assert.assertEquals(-9, args[5]);
    }

    @Test
    public void rewriteDoesNotTouchRequestedVisibleTypesWhenUserAlreadyHost() {
        Object[] args = new Object[]{
                "window",
                new LayoutParamsMarker(),
                4,
                0,
                10,
                -9,
        };

        WindowSessionArgs.rewriteAddToDisplayAsUserId(args, 10);
        Assert.assertEquals(-9, args[5]);
    }

    @Test
    public void rewriteNoopsWithoutLayoutParams() {
        Object[] args = new Object[]{0, 0, 0};
        Assert.assertNull(WindowSessionArgs.rewriteAddToDisplayAsUserId(args, 10));
        Assert.assertEquals(0, args[0]);
    }
}

package com.emr9402.ozayskydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

class UiAndOrbBehaviorTest {

    private fun repoRoot(): File =
        generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/AndroidManifest.xml").exists() }
            ?: throw AssertionError("Repository root not found")

    @Test
    fun panelOpenSwipeRejectsEdgeMarginShortAndDiagonalAndAcceptsValidRightSwipe() {
        val density = 2.75f
        val screenW = 1080f
        val edgePx = UiGestureMath.PANEL_SWIPE_EDGE_MARGIN_DP * density // 77f
        val minDistPx = UiGestureMath.PANEL_SWIPE_MIN_DISTANCE_DP * density // 302.5f

        // Left edge margin (<28dp) rejected
        assertFalse(
            UiGestureMath.isPanelOpenSwipe(
                startX = edgePx - 1f,
                endX = edgePx + minDistPx + 40f,
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Right edge margin (<28dp from right edge) rejected
        assertFalse(
            UiGestureMath.isPanelOpenSwipe(
                startX = screenW - edgePx + 1f,
                endX = screenW + 400f,
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Exact boundary distance (<=110dp) rejected
        assertFalse(
            UiGestureMath.isPanelOpenSwipe(
                startX = edgePx + 20f,
                endX = edgePx + 20f + minDistPx,
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Short distance rejected
        assertFalse(
            UiGestureMath.isPanelOpenSwipe(
                startX = 200f,
                endX = 200f + minDistPx - 50f,
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Wrong direction (right-to-left) rejected
        assertFalse(
            UiGestureMath.isPanelOpenSwipe(
                startX = 700f,
                endX = 200f,
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Diagonal/vertical ratio == 1.8 rejected
        val dx = 360f
        assertFalse(
            UiGestureMath.isPanelOpenSwipe(
                startX = 200f,
                endX = 200f + dx,
                startY = 500f,
                endY = 500f + dx / UiGestureMath.PANEL_SWIPE_MIN_RATIO,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Diagonal/vertical ratio < 1.8 rejected
        assertFalse(
            UiGestureMath.isPanelOpenSwipe(
                startX = 200f,
                endX = 200f + dx,
                startY = 500f,
                endY = 500f + 260f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Valid horizontal swipe with exact dy == 0f accepted (including at exact 28dp boundary)
        assertTrue(
            UiGestureMath.isPanelOpenSwipe(
                startX = edgePx,
                endX = edgePx + minDistPx + 1f,
                startY = 600f,
                endY = 600f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Valid slightly angled swipe (ratio > 1.8) accepted
        assertTrue(
            UiGestureMath.isPanelOpenSwipe(
                startX = 180f,
                endX = 620f,
                startY = 800f,
                endY = 920f,
                screenWidthPx = screenW,
                density = density
            )
        )
    }

    @Test
    fun panelCloseSwipeAcceptsValidLeftSwipeAndRejectsShortAndVertical() {
        val density = 3f
        val minDistPx = UiGestureMath.PANEL_SWIPE_MIN_DISTANCE_DP * density // 330f

        // Valid right-to-left swipe (dy == 0f)
        assertTrue(
            UiGestureMath.isPanelCloseSwipe(
                startX = 800f,
                endX = 800f - minDistPx - 10f,
                startY = 600f,
                endY = 600f,
                density = density
            )
        )

        // Valid slightly vertical right-to-left swipe (ratio > 1.8)
        assertTrue(
            UiGestureMath.isPanelCloseSwipe(
                startX = 800f,
                endX = 350f,
                startY = 600f,
                endY = 750f,
                density = density
            )
        )

        // Exact boundary distance (<=110dp) rejected
        assertFalse(
            UiGestureMath.isPanelCloseSwipe(
                startX = 800f,
                endX = 800f - minDistPx,
                startY = 600f,
                endY = 600f,
                density = density
            )
        )

        // Left-to-right swipe rejected
        assertFalse(
            UiGestureMath.isPanelCloseSwipe(
                startX = 200f,
                endX = 700f,
                startY = 600f,
                endY = 600f,
                density = density
            )
        )

        // Vertical swipe rejected (ratio <= 1.8)
        assertFalse(
            UiGestureMath.isPanelCloseSwipe(
                startX = 700f,
                endX = 300f,
                startY = 400f,
                endY = 700f,
                density = density
            )
        )
    }

    @Test
    fun smartSnapSnapsOnlyNearEdgesAcrossMultipleDensities() {
        val densities = listOf(1f, 2.75f, 3f)
        for (density in densities) {
            val screenW = (360f * density).roundToInt()
            val orbPx = (OrbLayoutHelper.ORB_SIZE_DP * density).roundToInt()
            val edgeMargin = (OrbLayoutHelper.ORB_EDGE_MARGIN_DP * density).roundToInt()
            val maxX = screenW - orbPx - edgeMargin
            val thresholdPx = OrbLayoutHelper.ORB_SNAP_THRESHOLD_DP * density

            // Near left edge (<56dp) snaps left
            val nearLeftX = (thresholdPx - 2f).toInt()
            assertEquals(
                "density=$density nearLeft",
                edgeMargin,
                OrbLayoutHelper.computeSmartSnapX(nearLeftX, orbPx, screenW, density)
            )

            // Near right edge (<56dp) snaps right
            val nearRightX = screenW - orbPx - (thresholdPx - 2f).toInt()
            assertEquals(
                "density=$density nearRight",
                maxX,
                OrbLayoutHelper.computeSmartSnapX(nearRightX, orbPx, screenW, density)
            )

            // Exact left threshold (>=56dp) stays right where dropped
            val exactLeft = kotlin.math.ceil(thresholdPx.toDouble()).toInt()
            assertEquals(
                "density=$density exactLeft",
                exactLeft,
                OrbLayoutHelper.computeSmartSnapX(exactLeft, orbPx, screenW, density)
            )

            // Middle of screen (>=56dp from both edges) stays at dropped X
            val midX = (screenW - orbPx) / 2
            assertEquals(
                "density=$density middle",
                midX,
                OrbLayoutHelper.computeSmartSnapX(midX, orbPx, screenW, density)
            )

            // Exact right threshold (>=56dp from right edge) stays right where dropped
            val exactRight = screenW - orbPx - kotlin.math.ceil(thresholdPx.toDouble()).toInt()
            assertEquals(
                "density=$density exactRight",
                exactRight,
                OrbLayoutHelper.computeSmartSnapX(exactRight, orbPx, screenW, density)
            )
        }
    }

    @Test
    fun shouldShowOrbForOrientationRespectsLandscapeAndWantedFlag() {
        assertFalse(OrbLayoutHelper.shouldShowOrbForOrientation(isLandscape = true, overlayWantedByUser = true))
        assertFalse(OrbLayoutHelper.shouldShowOrbForOrientation(isLandscape = true, overlayWantedByUser = false))
        assertFalse(OrbLayoutHelper.shouldShowOrbForOrientation(isLandscape = false, overlayWantedByUser = false))
        assertTrue(OrbLayoutHelper.shouldShowOrbForOrientation(isLandscape = false, overlayWantedByUser = true))
    }

    @Test
    fun starDrawableIsSymmetricWhite24dpVector() {
        val starFile = File(repoRoot(), "app/src/main/res/drawable/ic_skydive_star.xml")
        assertTrue("ic_skydive_star.xml must exist", starFile.exists())
        val xml = starFile.readText()
        assertTrue(xml.contains("<vector"))
        assertTrue(xml.contains("android:width=\"24dp\""))
        assertTrue(xml.contains("android:height=\"24dp\""))
        assertTrue(xml.contains("android:viewportWidth=\"24\""))
        assertTrue(xml.contains("android:viewportHeight=\"24\""))
        assertTrue(xml.contains("android:fillColor=\"#FFFFFF\""))
        assertTrue(xml.contains("android:pathData="))

        // Verify the 4-pointed star vertices are symmetric at (12,2), (22,12), (12,22), (2,12)
        assertTrue(xml.contains("M12,2"))
        assertTrue(xml.contains("22,12"))
        assertTrue(xml.contains("12,22"))
        assertTrue(xml.contains("2,12"))
        assertTrue(xml.contains("12,2 Z"))

        // Parse cubic Bezier coordinates and verify 4-fold rotational symmetry around (12, 12)
        val pathRegex = Regex("""android:pathData="([^"]+)"""")
        val pathData = pathRegex.find(xml)?.groupValues?.get(1)
            ?: throw AssertionError("pathData attribute missing")
        val numRegex = Regex("""-?\d+(?:\.\d+)?""")
        val nums = numRegex.findAll(pathData).map { it.value.toDouble() }.toList()
        // M(2) + 4 * C(6) + closing M-target already covered by last C endpoint = 2 + 24 = 26 values
        assertEquals("Expected 26 coordinates for M + 4 cubic curves", 26, nums.size)
        val points = nums.chunked(2).map { (x, y) -> Pair(x - 12.0, y - 12.0) }
        val pointSet = points.map { (x, y) ->
            Pair((x * 1000.0).roundToInt(), (y * 1000.0).roundToInt())
        }.toSet()
        for ((x, y) in points) {
            val rotated90 = Pair((-y * 1000.0).roundToInt(), (x * 1000.0).roundToInt())
            val mirroredX = Pair((-x * 1000.0).roundToInt(), (y * 1000.0).roundToInt())
            assertTrue("Point ($x,$y) missing 90-deg rotation counterpart", rotated90 in pointSet)
            assertTrue("Point ($x,$y) missing mirror-X counterpart", mirroredX in pointSet)
        }
    }

    @Test
    fun sourceInvariantsForOrbOverlayAndMainActivitySwipe() {
        val root = repoRoot()
        val svc = File(root, "app/src/main/java/com/emr9402/ozayskydive/OzayAccessibilityService.kt").readText()
        val main = File(root, "app/src/main/java/com/emr9402/ozayskydive/MainActivity.kt").readText()

        // Orb invariants in OzayAccessibilityService.kt
        assertEquals(46f, OrbLayoutHelper.ORB_SIZE_DP, 0f)
        assertEquals(56f, OrbLayoutHelper.ORB_SNAP_THRESHOLD_DP, 0f)
        assertTrue(svc.contains("OrbLayoutHelper.ORB_SIZE_DP"))
        assertTrue(svc.contains("FrameLayout(this)"))
        assertTrue(svc.contains("ImageView(this@OzayAccessibilityService)"))
        assertTrue(svc.contains("R.drawable.ic_skydive_star"))
        assertTrue(svc.contains("Gravity.CENTER"))
        assertTrue(svc.contains("setPadding(0, 0, 0, 0)"))
        assertTrue(svc.contains("override fun onConfigurationChanged(newConfig: Configuration)"))
        assertTrue(svc.contains("Configuration.ORIENTATION_LANDSCAPE"))
        assertTrue(svc.contains("Configuration.ORIENTATION_PORTRAIT"))
        assertTrue(svc.contains("View.GONE"))
        assertTrue(svc.contains("View.VISIBLE"))
        assertTrue(svc.contains("ValueAnimator.ofInt("))
        assertTrue(svc.contains("OrbLayoutHelper.computeSmartSnapX("))
        assertTrue(svc.contains("OrbLayoutHelper.shouldShowOrbForOrientation("))

        // MainActivity swipe invariants
        assertTrue(main.contains("override fun dispatchTouchEvent(ev: MotionEvent)"))
        assertTrue(main.contains("UiGestureMath.isPanelOpenSwipe("))
        assertTrue(main.contains("UiGestureMath.isPanelCloseSwipe("))
        assertTrue(main.contains("openSkydivePanelSmooth()"))
        assertTrue(main.contains("closeSkydivePanelSmooth()"))
        assertTrue(main.contains("skydivePanel.animate()"))
    }
}

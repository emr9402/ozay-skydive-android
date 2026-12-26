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
    fun ozayMenuOpenSwipeMatchesRightSwipeThresholdsAndBoundaries() {
        assertEquals(28f, UiGestureMath.PANEL_SWIPE_EDGE_MARGIN_DP, 0f)
        assertEquals(90f, UiGestureMath.PANEL_SWIPE_MIN_DISTANCE_DP, 0f)
        assertEquals(1.5f, UiGestureMath.PANEL_SWIPE_MIN_RATIO, 0f)

        val density = 2.75f
        val screenW = 1080f
        val edgePx = UiGestureMath.PANEL_SWIPE_EDGE_MARGIN_DP * density // 77f
        val minDistPx = UiGestureMath.PANEL_SWIPE_MIN_DISTANCE_DP * density // 247.5f
        val maxDyAtMinDist = minDistPx / UiGestureMath.PANEL_SWIPE_MIN_RATIO // 165f

        // Left edge margin (<28dp) rejected
        assertFalse(
            UiGestureMath.isMainSwipeRight(
                startX = edgePx - 1f,
                endX = edgePx + minDistPx + 40f,
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )
        assertFalse(
            UiGestureMath.isOzayMenuOpenSwipe(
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
            UiGestureMath.isOzayMenuOpenSwipe(
                startX = screenW - edgePx + 1f,
                endX = screenW + 400f,
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Short distance (<90dp) rejected
        assertFalse(
            UiGestureMath.isOzayMenuOpenSwipe(
                startX = 200f,
                endX = 200f + minDistPx - 1f,
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Left swipe rejected
        assertFalse(
            UiGestureMath.isMainSwipeRight(
                startX = 700f,
                endX = 200f,
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Diagonal/vertical ratio < 1.5 rejected
        assertFalse(
            UiGestureMath.isOzayMenuOpenSwipe(
                startX = 200f,
                endX = 200f + minDistPx,
                startY = 500f,
                endY = 500f + maxDyAtMinDist + 1f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Exact boundary distance (90dp), exact ratio (1.5f), and exact left edge (28dp) accepted
        assertTrue(
            UiGestureMath.isMainSwipeRight(
                startX = edgePx,
                endX = edgePx + minDistPx,
                startY = 600f,
                endY = 600f + maxDyAtMinDist,
                screenWidthPx = screenW,
                density = density
            )
        )
        assertTrue(
            UiGestureMath.isOzayMenuOpenSwipe(
                startX = edgePx,
                endX = edgePx + minDistPx,
                startY = 600f,
                endY = 600f - maxDyAtMinDist,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Valid horizontal swipe away from edges accepted
        assertTrue(
            UiGestureMath.isOzayMenuOpenSwipe(
                startX = 180f,
                endX = 520f,
                startY = 800f,
                endY = 920f,
                screenWidthPx = screenW,
                density = density
            )
        )
    }

    @Test
    fun panelOpenSwipeMatchesLeftSwipeThresholdsAndBoundaries() {
        val density = 2.75f
        val screenW = 1080f
        val edgePx = UiGestureMath.PANEL_SWIPE_EDGE_MARGIN_DP * density // 77f
        val minDistPx = UiGestureMath.PANEL_SWIPE_MIN_DISTANCE_DP * density // 247.5f
        val maxDyAtMinDist = minDistPx / UiGestureMath.PANEL_SWIPE_MIN_RATIO // 165f

        // Left edge margin (<28dp) rejected
        assertFalse(
            UiGestureMath.isMainSwipeLeft(
                startX = edgePx - 1f,
                endX = -200f,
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
                endX = screenW - edgePx - minDistPx - 40f,
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Short distance (<90dp) rejected
        assertFalse(
            UiGestureMath.isPanelOpenSwipe(
                startX = 700f,
                endX = 700f - (minDistPx - 1f),
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Right swipe rejected
        assertFalse(
            UiGestureMath.isMainSwipeLeft(
                startX = 200f,
                endX = 700f,
                startY = 500f,
                endY = 500f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Diagonal/vertical ratio < 1.5 rejected
        assertFalse(
            UiGestureMath.isPanelOpenSwipe(
                startX = 700f,
                endX = 700f - minDistPx,
                startY = 500f,
                endY = 500f + maxDyAtMinDist + 1f,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Exact boundary distance (90dp), exact ratio (1.5f), and exact right edge (28dp) accepted
        assertTrue(
            UiGestureMath.isMainSwipeLeft(
                startX = screenW - edgePx,
                endX = screenW - edgePx - minDistPx,
                startY = 600f,
                endY = 600f + maxDyAtMinDist,
                screenWidthPx = screenW,
                density = density
            )
        )
        assertTrue(
            UiGestureMath.isPanelOpenSwipe(
                startX = screenW - edgePx,
                endX = screenW - edgePx - minDistPx,
                startY = 600f,
                endY = 600f - maxDyAtMinDist,
                screenWidthPx = screenW,
                density = density
            )
        )

        // Valid angled left swipe away from edges accepted
        assertTrue(
            UiGestureMath.isPanelOpenSwipe(
                startX = 820f,
                endX = 480f,
                startY = 800f,
                endY = 920f,
                screenWidthPx = screenW,
                density = density
            )
        )
    }

    @Test
    fun panelCloseSwipeMatchesRightSwipeThresholdsAndBoundaries() {
        val density = 3f
        val minDistPx = UiGestureMath.PANEL_SWIPE_MIN_DISTANCE_DP * density // 270f
        val maxDyAtMinDist = minDistPx / UiGestureMath.PANEL_SWIPE_MIN_RATIO // 180f

        // Valid left-to-right swipe (dy == 0f)
        assertTrue(
            UiGestureMath.isPanelCloseSwipe(
                startX = 200f,
                endX = 200f + minDistPx + 10f,
                startY = 600f,
                endY = 600f,
                density = density
            )
        )

        // Exact boundary distance (90dp) and exact ratio (1.5f) accepted
        assertTrue(
            UiGestureMath.isPanelCloseSwipe(
                startX = 200f,
                endX = 200f + minDistPx,
                startY = 600f,
                endY = 600f + maxDyAtMinDist,
                density = density
            )
        )

        // Short distance (<90dp) rejected
        assertFalse(
            UiGestureMath.isPanelCloseSwipe(
                startX = 200f,
                endX = 200f + minDistPx - 1f,
                startY = 600f,
                endY = 600f,
                density = density
            )
        )

        // Left swipe rejected
        assertFalse(
            UiGestureMath.isPanelCloseSwipe(
                startX = 800f,
                endX = 200f,
                startY = 600f,
                endY = 600f,
                density = density
            )
        )

        // Vertical/diagonal swipe (ratio < 1.5) rejected
        assertFalse(
            UiGestureMath.isPanelCloseSwipe(
                startX = 200f,
                endX = 200f + minDistPx,
                startY = 400f,
                endY = 400f + maxDyAtMinDist + 1f,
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
    fun orbDismissHelperComputesCentersAndRadiusAcrossDensities() {
        assertEquals(20f, OrbLayoutHelper.ORB_CLOSE_BADGE_SIZE_DP, 0f)
        assertEquals(58f, OrbLayoutHelper.ORB_WRAPPER_SIZE_DP, 0f)
        assertEquals(56f, OrbDismissHelper.DISMISS_TARGET_SIZE_DP, 0f)
        assertEquals(84f, OrbDismissHelper.DISMISS_WRAPPER_SIZE_DP, 0f)
        assertEquals(44f, OrbDismissHelper.DISMISS_BOTTOM_MARGIN_DP, 0f)
        assertEquals(76f, OrbDismissHelper.DISMISS_PROXIMITY_RADIUS_DP, 0f)
        assertEquals(1.18f, OrbDismissHelper.DISMISS_ACTIVE_SCALE, 0f)
        assertEquals(28L, OrbDismissHelper.DISMISS_HAPTIC_MS)
        assertEquals(8f, OrbDismissHelper.DRAG_SLOP_DP, 0f)

        val densities = listOf(1f, 2.75f, 3f)
        for (density in densities) {
            val screenW = (360f * density).roundToInt()
            val screenH = (800f * density).roundToInt()
            val wrapperPx = (OrbLayoutHelper.ORB_WRAPPER_SIZE_DP * density).roundToInt()
            val expectedCx = screenW / 2f
            val expectedCy = screenH - 72f * density // 44dp + 56dp / 2
            val radiusPx = OrbDismissHelper.DISMISS_PROXIMITY_RADIUS_DP * density

            val (cx, cy) = OrbDismissHelper.computeDismissTargetCenter(screenW, screenH, density)
            assertEquals("density=$density cx", expectedCx, cx, 0.001f)
            assertEquals("density=$density cy", expectedCy, cy, 0.001f)

            val (orbCx, orbCy) = OrbDismissHelper.computeOrbCenter(100, 200, wrapperPx)
            assertEquals("density=$density orbCx", 100f + wrapperPx / 2f, orbCx, 0.001f)
            assertEquals("density=$density orbCy", 200f + wrapperPx / 2f, orbCy, 0.001f)

            // Inside radius
            assertTrue(
                "density=$density inside",
                OrbDismissHelper.isWithinDismissRadius(cx, cy, cx, cy, density)
            )
            assertTrue(
                "density=$density insideOffset",
                OrbDismissHelper.isInDismissZone(cx + radiusPx * 0.5f, cy, screenW, screenH, density)
            )

            // Exact boundary
            assertTrue(
                "density=$density exactBoundaryX",
                OrbDismissHelper.isWithinDismissRadius(cx + radiusPx, cy, cx, cy, density)
            )
            assertTrue(
                "density=$density exactBoundaryY",
                OrbDismissHelper.isInDismissZone(cx, cy - radiusPx, screenW, screenH, density)
            )

            // Outside radius
            assertFalse(
                "density=$density outside",
                OrbDismissHelper.isWithinDismissRadius(cx + radiusPx + 1f, cy, cx, cy, density)
            )
            assertFalse(
                "density=$density outsideBottom",
                OrbDismissHelper.isInDismissZone(cx, cy + radiusPx + 0.5f, screenW, screenH, density)
            )

            // Top and middle screen positions rejected
            assertFalse(
                "density=$density top",
                OrbDismissHelper.isInDismissZone(cx, 0f, screenW, screenH, density)
            )
            assertFalse(
                "density=$density middle",
                OrbDismissHelper.isInDismissZone(cx, screenH / 2f, screenW, screenH, density)
            )

            // Window coordinate variant: centered directly over target vs top/middle
            val winCenterX = (cx - wrapperPx / 2f).roundToInt()
            val winCenterY = (cy - wrapperPx / 2f).roundToInt()
            assertTrue(
                "density=$density windowInside",
                OrbDismissHelper.isInDismissZoneForWindow(winCenterX, winCenterY, wrapperPx, screenW, screenH, density)
            )
            assertFalse(
                "density=$density windowMiddle",
                OrbDismissHelper.isInDismissZoneForWindow(winCenterX, screenH / 2, wrapperPx, screenW, screenH, density)
            )
            assertFalse(
                "density=$density windowTop",
                OrbDismissHelper.isInDismissZoneForWindow(0, 0, wrapperPx, screenW, screenH, density)
            )

            // NaN guard
            assertFalse(
                "density=$density nanOrbX",
                OrbDismissHelper.isWithinDismissRadius(Float.NaN, cy, cx, cy, density)
            )
            assertFalse(
                "density=$density nanTargetY",
                OrbDismissHelper.isWithinDismissRadius(cx, cy, cx, Float.NaN, density)
            )
        }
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
    fun orbCloseDrawableIsSymmetricWhite24dpCrossVector() {
        val closeFile = File(repoRoot(), "app/src/main/res/drawable/ic_orb_close.xml")
        assertTrue("ic_orb_close.xml must exist", closeFile.exists())
        val xml = closeFile.readText()
        assertTrue(xml.contains("<vector"))
        assertTrue(xml.contains("android:width=\"24dp\""))
        assertTrue(xml.contains("android:height=\"24dp\""))
        assertTrue(xml.contains("android:viewportWidth=\"24\""))
        assertTrue(xml.contains("android:viewportHeight=\"24\""))
        assertTrue(xml.contains("android:strokeColor=\"#FFFFFF\""))
        assertTrue(xml.contains("android:fillColor=\"#00000000\""))

        val pathRegex = Regex("""android:pathData="([^"]+)"""")
        val pathData = pathRegex.find(xml)?.groupValues?.get(1)
            ?: throw AssertionError("pathData attribute missing")
        val numRegex = Regex("""-?\d+(?:\.\d+)?""")
        val nums = numRegex.findAll(pathData).map { it.value.toDouble() }.toList()
        // Two line segments: M(x1,y1) L(x2,y2) M(x3,y3) L(x4,y4) = 8 coordinates
        assertEquals("Expected 8 coordinates for two cross segments", 8, nums.size)
        val points = nums.chunked(2).map { (x, y) -> Pair(x - 12.0, y - 12.0) }
        val pointSet = points.map { (x, y) ->
            Pair((x * 1000.0).roundToInt(), (y * 1000.0).roundToInt())
        }.toSet()
        for ((x, y) in points) {
            val rotated90 = Pair((-y * 1000.0).roundToInt(), (x * 1000.0).roundToInt())
            val mirroredX = Pair((-x * 1000.0).roundToInt(), (y * 1000.0).roundToInt())
            val mirroredY = Pair((x * 1000.0).roundToInt(), (-y * 1000.0).roundToInt())
            assertTrue("Point ($x,$y) missing 90-deg rotation counterpart", rotated90 in pointSet)
            assertTrue("Point ($x,$y) missing mirror-X counterpart", mirroredX in pointSet)
            assertTrue("Point ($x,$y) missing mirror-Y counterpart", mirroredY in pointSet)
        }
        // Each stroke segment passes symmetrically through (12, 12)
        val (p1, p2, p3, p4) = points
        assertEquals(0.0, p1.first + p2.first, 0.001)
        assertEquals(0.0, p1.second + p2.second, 0.001)
        assertEquals(0.0, p3.first + p4.first, 0.001)
        assertEquals(0.0, p3.second + p4.second, 0.001)
    }

    @Test
    fun sourceInvariantsForOrbOverlayAndMainActivitySwipe() {
        val root = repoRoot()
        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        val layout = File(root, "app/src/main/res/layout/activity_main.xml").readText()
        val svc = File(root, "app/src/main/java/com/emr9402/ozayskydive/OzayAccessibilityService.kt").readText()
        val main = File(root, "app/src/main/java/com/emr9402/ozayskydive/MainActivity.kt").readText()

        // Manifest invariant
        assertTrue(manifest.contains("android.permission.VIBRATE"))

        // activity_main.xml invariants
        assertFalse(layout.contains("btnOpenSkydive"))
        assertFalse(layout.contains("chipDot"))
        assertTrue(layout.contains("""android:hint="Komut yaz...""""))

        // Orb invariants in OzayAccessibilityService.kt
        assertEquals(46f, OrbLayoutHelper.ORB_SIZE_DP, 0f)
        assertEquals(56f, OrbLayoutHelper.ORB_SNAP_THRESHOLD_DP, 0f)
        assertTrue(svc.contains("OrbLayoutHelper.ORB_SIZE_DP"))
        assertTrue(svc.contains("OrbLayoutHelper.ORB_WRAPPER_SIZE_DP"))
        assertTrue(svc.contains("OrbDismissHelper"))
        assertTrue(svc.contains("FrameLayout(this)"))
        assertTrue(svc.contains("ImageView(this@OzayAccessibilityService)"))
        assertTrue(svc.contains("R.drawable.ic_skydive_star"))
        assertTrue(svc.contains("R.drawable.ic_orb_close"))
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
        assertTrue(svc.contains("setOnClickListener { hideOverlay() }"))
        assertTrue(Regex("""else if \(shouldDismiss\)\s*\{\s*hideOverlay\(\)""").containsMatchIn(svc))
        assertTrue(svc.contains("VibrationEffect.createOneShot"))
        // Verify dismiss target window is created before adding the Orb root window (z-order)
        val createDismissIdx = svc.indexOf("createDismissTargetWindow()")
        val addRootIdx = svc.indexOf("wm?.addView(root, params)")
        assertTrue(createDismissIdx in 1 until addRootIdx)

        // MainActivity invariants
        assertFalse(main.contains("btnOpenSkydive"))
        assertFalse(main.contains("chipDot"))
        assertTrue(main.contains("#top-cloud-btn"))
        assertTrue(main.contains("#cloud-pop"))
        assertTrue(main.contains("override fun dispatchTouchEvent(ev: MotionEvent)"))
        assertTrue(main.contains("UiGestureMath.isOzayMenuOpenSwipe("))
        assertTrue(main.contains("UiGestureMath.isPanelOpenSwipe("))
        assertTrue(main.contains("UiGestureMath.isPanelCloseSwipe("))
        assertTrue(main.contains("openOzaySideMenu()"))
        assertTrue(main.contains("openSkydivePanelSmooth()"))
        assertTrue(main.contains("closeSkydivePanelSmooth()"))
        assertTrue(main.contains("OPEN_OZAY_MENU_JS"))
        assertTrue(main.contains("LEFT_SWIPE_MAIN_JS"))
        assertTrue(main.contains("OZAY_UI_CLEANUP_JS"))
        assertTrue(main.contains("skydivePanel.animate()"))
        assertTrue(main.contains("closed_drawer"))
        assertTrue(main.contains("open_skydive"))
    }
}

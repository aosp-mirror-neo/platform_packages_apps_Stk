/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.stk;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.telephony.TelephonyManager;
import android.os.Handler;
import android.os.Message;
import java.lang.reflect.Field;

import com.android.internal.telephony.cat.AppInterface;
import com.android.internal.telephony.cat.CatCmdMessage;
import com.android.internal.telephony.cat.Menu;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;

/**
 * Comprehensive unit tests for {@link StkAppService}. Verifies multi-SIM context management,
 * pending activity/dialog state tracking, visibility flags, menu retrieval, and multi-SIM dynamic
 * configuration changes.
 */
@RunWith(RobolectricTestRunner.class)
public class StkAppServiceTest {

    @Mock private TelephonyManager mMockTelephonyManager;
    @Mock private AppInterface mMockCatService0;
    @Mock private AppInterface mMockCatService1;

    private ServiceController<StkAppService> mController;
    private StkAppService mService;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        shadowOf(RuntimeEnvironment.getApplication())
                .setSystemService(Context.TELEPHONY_SERVICE, mMockTelephonyManager);
        when(mMockTelephonyManager.getActiveModemCount()).thenReturn(2);
        when(mMockTelephonyManager.getSupportedModemCount()).thenReturn(2);

        mController = Robolectric.buildService(StkAppService.class);
        mService = mController.create().get();
        mService.setStkServiceForTest(0, mMockCatService0);
        mService.setStkServiceForTest(1, mMockCatService1);
        shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    @After
    public void tearDown() {
        shadowOf(android.os.Looper.getMainLooper()).idle();
        StkAppService.setInstanceForTest(null);
        if (mController != null) {
            mController.destroy();
        }
    }

    /** Verifies getInstance returns the created service singleton instance. */
    @Test
    public void testGetInstance_serviceCreated_returnsSingleton() {
        Assert.assertSame(
                "Must return active service singleton", mService, StkAppService.getInstance());
    }

    /**
     * Verifies indicateMenuVisibility updates mMenuIsVisible inside the StkContext for valid slot
     * ID.
     */
    @Test
    public void testIndicateMenuVisibility_validSlotId_updatesMenuVisibilityState() {
        mService.indicateMenuVisibility(true, 0);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        StkAppService.StkContext context = mService.getStkContext(0);
        Assert.assertTrue("Slot 0 menu visibility must be set to true", context.mMenuIsVisible);

        mService.indicateMenuVisibility(false, 0);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        Assert.assertFalse(
                "Slot 0 menu visibility must be updated to false", context.mMenuIsVisible);
    }

    /**
     * Verifies indicateMenuVisibility safely ignores invalid or out-of-bounds slot IDs without
     * throwing exceptions.
     */
    @Test
    public void testIndicateMenuVisibility_invalidSlotId_doesNotThrowException() {
        mService.indicateMenuVisibility(true, -1);
        mService.indicateMenuVisibility(true, 999);
        shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    /** Verifies setDisplayTextDlgVisibility updates mDisplayTextDlgIsVisible inside StkContext. */
    @Test
    public void testSetDisplayTextDlgVisibility_validSlotId_updatesDialogVisibilityState() {
        mService.setDisplayTextDlgVisibility(true, 1);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        StkAppService.StkContext context = mService.getStkContext(1);
        Assert.assertTrue(
                "Slot 1 dialog visibility must be true", context.mDisplayTextDlgIsVisible);
    }

    /**
     * Verifies isInputPending returns the mIsInputPending status of the corresponding slot context.
     */
    @Test
    public void testIsInputPending_validSlotId_returnsCorrectState() {
        mService.getStkContext(0).mIsInputPending = true;
        mService.getStkContext(1).mIsInputPending = false;

        Assert.assertTrue("Slot 0 input pending must be true", mService.isInputPending(0));
        Assert.assertFalse("Slot 1 input pending must be false", mService.isInputPending(1));
        Assert.assertFalse("Out of bounds slot must return false", mService.isInputPending(99));
    }

    /**
     * Verifies isMenuPending returns the mIsMenuPending status of the corresponding slot context.
     */
    @Test
    public void testIsMenuPending_validSlotId_returnsCorrectState() {
        mService.getStkContext(1).mIsMenuPending = true;

        Assert.assertTrue("Slot 1 menu pending must be true", mService.isMenuPending(1));
        Assert.assertFalse("Slot 0 menu pending must be false", mService.isMenuPending(0));
    }

    /**
     * Verifies isDialogPending returns the mIsDialogPending status of the corresponding slot
     * context.
     */
    @Test
    public void testIsDialogPending_validSlotId_returnsCorrectState() {
        mService.getStkContext(0).mIsDialogPending = true;

        Assert.assertTrue("Slot 0 dialog pending must be true", mService.isDialogPending(0));
        Assert.assertFalse("Slot 1 dialog pending must be false", mService.isDialogPending(1));
    }

    /**
     * Verifies isMainMenuAvailable returns true when lastSelectedItem is null and false when
     * non-null.
     */
    @Test
    public void testIsMainMenuAvailable_evaluatesLastSelectedItem() {
        mService.getStkContext(0).lastSelectedItem = null;
        mService.getStkContext(1).lastSelectedItem = "Item 1";

        Assert.assertTrue(
                "Main menu must be available when lastSelectedItem is null",
                mService.isMainMenuAvailable(0));
        Assert.assertFalse(
                "Main menu must not be available when lastSelectedItem is set",
                mService.isMainMenuAvailable(1));
    }

    /** Verifies getMenu returns stored current menu for valid slot and null for invalid slot. */
    @Test
    public void testGetMenu_returnsStoredMenuForSlot() {
        Menu menu = new Menu();
        menu.title = "Test Menu";
        mService.getStkContext(0).mCurrentMenu = menu;

        Assert.assertSame("Must return stored current menu for slot 0", menu, mService.getMenu(0));
        Assert.assertNull("Must return null for slot 1", mService.getMenu(1));
        Assert.assertNull("Must return null for invalid slot", mService.getMenu(-5));
    }

    /** Verifies getMainMenu retrieves menu from mMainCmd in StkContext. */
    @Test
    public void testGetMainMenu_mainCmdPresent_returnsMainMenu() {
        CatCmdMessage mockMainCmd = mock(CatCmdMessage.class);
        Menu menu = new Menu();
        menu.title = "SIM Main Menu";
        when(mockMainCmd.getMenu()).thenReturn(menu);
        mService.getStkContext(1).mMainCmd = mockMainCmd;

        Menu retrievedMenu = mService.getMainMenu(1);
        Assert.assertNotNull("Retrieved main menu must not be null", retrievedMenu);
        Assert.assertEquals("Title must match", "SIM Main Menu", retrievedMenu.title);
    }

    /** Verifies pending activity instance getter and setter inside StkContext. */
    @Test
    public void testStkContext_setAndGetPendingActivityInstance_managesActivityRef() {
        StkAppService.StkContext context = mService.getStkContext(0);
        Activity mockActivity = mock(Activity.class);

        context.setPendingActivityInstance(mockActivity);
        if (mService.mServiceLooper != null) {
            shadowOf(mService.mServiceLooper).idle();
        }
        Assert.assertSame(
                "Pending activity must match set instance",
                mockActivity,
                context.getPendingActivityInstance());
    }

    /** Verifies pending dialog instance getter and setter inside StkContext. */
    @Test
    public void testStkContext_setAndGetPendingDialogInstance_managesDialogRef() {
        StkAppService.StkContext context = mService.getStkContext(0);
        Activity mockDialog = mock(Activity.class);

        context.setPendingDialogInstance(mockDialog);
        if (mService.mServiceLooper != null) {
            shadowOf(mService.mServiceLooper).idle();
        }
        Assert.assertSame(
                "Pending dialog must match set instance",
                mockDialog,
                context.getPendingDialogInstance());
    }

    /** Verifies immediate dialog instance getter and setter inside StkContext. */
    @Test
    public void testStkContext_setAndGetImmediateDialogInstance_managesImmediateDialogRef() {
        StkAppService.StkContext context = mService.getStkContext(0);
        Activity mockImmediateDialog = mock(Activity.class);

        context.setImmediateDialogInstance(mockImmediateDialog);
        if (mService.mServiceLooper != null) {
            shadowOf(mService.mServiceLooper).idle();
        }
        Assert.assertSame(
                "Immediate dialog must match set instance",
                mockImmediateDialog,
                context.getImmediateDialogInstance());
    }

    /** Verifies multi-SIM dynamic configuration change updates active modem contexts. */
    @Test
    public void testHandleMultiSimConfigChanged_updatesModemCount() throws Exception {
        // Initially, we have 2 modems (set up in setUp())
        Assert.assertNotNull("Slot 0 context must exist initially", mService.getStkContext(0));
        Assert.assertNotNull("Slot 1 context must exist initially", mService.getStkContext(1));

        // Mock telephony manager to return 1 modem now
        when(mMockTelephonyManager.getActiveModemCount()).thenReturn(1);

        // Get mServiceHandler via reflection
        Field handlerField = StkAppService.class.getDeclaredField("mServiceHandler");
        handlerField.setAccessible(true);
        Handler handler = (Handler) handlerField.get(mService);

        // Get EVENT_MULTI_SIM_CONFIG_CHANGED value via reflection
        Field eventField = StkAppService.class.getDeclaredField("EVENT_MULTI_SIM_CONFIG_CHANGED");
        eventField.setAccessible(true);
        int eventId = eventField.getInt(null);

        // Send message to handler
        Message msg = handler.obtainMessage(eventId);
        handler.sendMessage(msg);

        // Idle the service looper to process the message
        if (mService.mServiceLooper != null) {
            shadowOf(mService.mServiceLooper).idle();
        }

        // Verify that Slot 1 context is now null (removed) and Slot 0 still exists
        Assert.assertNotNull("Slot 0 context must still exist", mService.getStkContext(0));
        Assert.assertNull("Slot 1 context must be cleaned up", mService.getStkContext(1));
    }
}

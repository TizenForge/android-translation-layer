package test.junit;

import android.app.Fragment;
import android.app.FragmentManager;
import android.content.Intent;

public class StoppedFragmentManagerTest extends FragmentCase {
	private static final String DESTROYED = "Activity has been destroyed";

	public static class CoverActivity extends HostActivity {
	}

	public static class SingleTopActivity extends HostActivity {
		volatile boolean stopped;
		volatile String newIntent;

		@Override
		protected void onStop() {
			super.onStop();
			stopped = true;
		}

		@Override
		protected void onNewIntent(Intent intent) {
			super.onNewIntent(intent);
			String commit = failure(new Runnable() {
				@Override
				public void run() {
					getFragmentManager().beginTransaction().add(android.R.id.widget_frame, PageFragment.of("N"), "N").commit();
				}
			});
			newIntent = getFragmentManager().isStateSaved() + " " + commit;
		}
	}

	@Override
	Class<? extends HostActivity> activityClass() {
		return SingleTopActivity.class;
	}

	private void assertFailures(final FragmentManager used, String message, int count) {
		final String[] failures = new String[5];
		onMain(new Runnable() {
			@Override
			public void run() {
				failures[0] = failure(new Runnable() {
					@Override
					public void run() {
						used.beginTransaction().add(PageFragment.of("S"), "S").commit();
					}
				});
				failures[1] = failure(new Runnable() {
					@Override
					public void run() {
						used.popBackStack();
					}
				});
				failures[2] = failure(new Runnable() {
					@Override
					public void run() {
						used.popBackStack("1", 0);
					}
				});
				failures[3] = failure(new Runnable() {
					@Override
					public void run() {
						used.popBackStackImmediate();
					}
				});
				failures[4] = failure(new Runnable() {
					@Override
					public void run() {
						used.beginTransaction().add(PageFragment.of("S"), "S").commitNow();
					}
				});
			}
		});
		for (int i = 0; i < failures.length; i++)
			assertTrue(i + " " + failures[i], failures[i].startsWith(i < count ? "IllegalStateException: " + message : "NullPointerException"));
	}

	private PageFragment openTwo() {
		final PageFragment[] page = {null};
		onMain(new Runnable() {
			@Override
			public void run() {
				page[0] = addPage("X");
				replacePage("Y", "1");
			}
		});
		return page[0];
	}

	private static String failureOfStart(final Fragment fragment) {
		String failure = failure(new Runnable() {
			@Override
			public void run() {
				fragment.startActivity(new Intent("test.junit.NONE"));
			}
		});
		return failure.replace(fragment.toString(), "F");
	}

	private void commitWithStateLoss(final FragmentManager used) {
		onMain(new Runnable() {
			@Override
			public void run() {
				used.beginTransaction().add(PageFragment.of("L"), "L").commitAllowingStateLoss();
			}
		});
		getInstrumentation().waitForIdleSync();
	}

	public void testManagerOfARecreatedActivity() {
		PageFragment page = openTwo();
		FragmentManager old = manager;
		recreate();
		assertTrue(old.isDestroyed());
		assertTrue(old.isStateSaved());
		assertFalse(manager.isStateSaved());
		assertFailures(old, STATE_SAVED, 4);
		commitWithStateLoss(old);
		assertNull(old.findFragmentByTag("L"));
		assertEquals("null", FragmentTransactionTest.state(page));
		assertEquals("IllegalStateException: Fragment F not attached to Activity", failureOfStart(page));
	}

	public void testManagerOfAFinishedActivity() {
		PageFragment page = openTwo();
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.finish();
			}
		});
		awaitDestroyed(activity);
		assertTrue(manager.isDestroyed());
		assertFalse(manager.isStateSaved());
		assertFailures(manager, DESTROYED, 3);
		commitWithStateLoss(manager);
		assertNull(manager.findFragmentByTag("L"));
		assertEquals(1, manager.getBackStackEntryCount());
		assertEquals("null", FragmentTransactionTest.state(page));
	}

	private HostActivity cover() {
		HostActivity cover = (HostActivity)getInstrumentation().startActivitySync(new Intent(activity, CoverActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		new Condition() {
			@Override
			boolean met() {
				return ((SingleTopActivity)activity).stopped && manager.isStateSaved();
			}
		}.await();
		return cover;
	}

	public void testManagerOfAStoppedActivity() {
		openTwo();
		HostActivity cover = cover();
		assertFailures(manager, STATE_SAVED, 5);
		onMain(new Runnable() {
			@Override
			public void run() {
				manager.beginTransaction().add(PageFragment.of("L"), "L").commitNowAllowingStateLoss();
			}
		});
		assertNotNull(manager.findFragmentByTag("L"));
		assertNull(manager.findFragmentByTag("S"));
		assertEquals(1, manager.getBackStackEntryCount());
		finishCover(cover);
	}

	private void finishCover(final HostActivity cover) {
		onMain(new Runnable() {
			@Override
			public void run() {
				cover.finish();
			}
		});
		awaitDestroyed(cover);
	}

	public void testCommitWorksInOnNewIntent() {
		final HostActivity cover = cover();
		onMain(new Runnable() {
			@Override
			public void run() {
				cover.startActivity(new Intent(cover, SingleTopActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return activity.resumed;
			}
		}.await();
		getInstrumentation().waitForIdleSync();
		assertEquals("false none", ((SingleTopActivity)activity).newIntent);
		assertEquals("N", shown());
		awaitDestroyed(cover);
	}
}

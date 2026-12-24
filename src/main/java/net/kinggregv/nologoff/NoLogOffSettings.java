package net.kinggregv.nologoff;

import carpet.api.settings.Rule;
import carpet.api.settings.RuleCategory;

/** Rules shown in /carpet. */
public class NoLogOffSettings {
	@Rule(categories = {RuleCategory.FEATURE, RuleCategory.SURVIVAL})
	public static boolean noLogOff = true;
}

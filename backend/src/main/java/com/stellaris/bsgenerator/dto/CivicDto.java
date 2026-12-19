package com.stellaris.bsgenerator.dto;

import com.stellaris.bsgenerator.model.Civic;
import com.stellaris.bsgenerator.swap.NameSwap;
import com.stellaris.bsgenerator.swap.SwapContext;
import com.stellaris.bsgenerator.parser.LocalizationService;
import org.springframework.lang.Nullable;

import java.util.function.Predicate;

public record CivicDto(String id, @Nullable String displayName, String iconId) {
    public static CivicDto from(Civic c, LocalizationService loc) {
        return from(c, SwapContext.EMPTY, loc, id -> false);
    }

    /**
     * The civic as the game shows it for this empire: display-name swaps (Rogue Servitor turns Hyper Lubrication Basin
     * into Mutagenic Spas) change the name, and the icon when the swapped name is itself a civic.
     */
    public static CivicDto from(Civic c, SwapContext ctx, LocalizationService loc, Predicate<String> isCivicId) {
        String key = NameSwap.resolve(c.nameSwaps(), ctx).orElse(c.id());
        String name = loc.getDisplayName(key);
        if (name == null) {
            key = c.id();
            name = loc.getDisplayName(c.id());
        }
        String iconId = isCivicId.test(key) ? key : c.id();
        return new CivicDto(c.id(), name, iconId);
    }
}

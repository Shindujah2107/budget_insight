package com.moneyreserve.dto;

/**
 * A shop customers put in a category themselves ("Use this for every payment from …"), for the
 * admin to turn into a rule for everyone (V1.35.0). Never automatic: the admin approves it, which
 * opens a rule draft that still needs publishing.
 *
 * <p>Counts only, and only for shops at least k distinct customers chose a category for (k is the
 * merchant privacy threshold, 5 in production). No user, amount or SMS text.
 *
 * @param merchant the shop as customers' choices store it (normalised: upper case, single spaces)
 * @param categoryCode the category most of them chose
 * @param categoryName its English name
 * @param agreeing customers who chose that category
 * @param choosing customers who chose any category for this shop
 * @param nowCategory what the current rules (drafts included) give the shop for everyone, or OTHER
 */
public record AdminCustomerSuggestion(
    String merchant, String categoryCode, String categoryName, long agreeing, long choosing, String nowCategory) {}

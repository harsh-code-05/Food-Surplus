export const defaults = { query: '', diet: '', budget: '', sort: 'distance' };

export function findMeals(items, filters, now) {
  const terms = filters.query.trim().toLowerCase().split(/\s+/);
  const available = items.filter(
    (item) =>
      item.remainingServings > 0 &&
      Date.parse(item.sellUntil) > now &&
      Date.parse(item.pickupEndAt) > now,
  );
  const matches = available.filter((item) => {
    const name = (item.foodName + ' ' + item.restaurantName).toLowerCase();
    return (
      terms.every((term) => name.includes(term)) &&
      (!filters.diet || item.foodType === filters.diet) &&
      (!filters.budget || item.discountedPriceInr <= Number(filters.budget))
    );
  });
  const score = (item) => {
    switch (filters.sort) {
      case 'price':
        return item.discountedPriceInr;
      case 'pickup':
        return Date.parse(item.pickupStartAt);
      case 'closing':
        return Date.parse(item.sellUntil);
      default:
        return item.distanceKm;
    }
  };
  matches.sort((a, b) => score(a) - score(b) || a.distanceKm - b.distanceKm);
  return { matches, total: available.length };
}

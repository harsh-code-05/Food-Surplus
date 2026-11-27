import type { FoodType } from '../types/api';

interface DietBadgeProps {
  foodType: FoodType;
}

export function DietBadge({ foodType }: DietBadgeProps) {
  const isNonVeg = foodType === 'NON_VEG';
  const label = isNonVeg ? 'Non-Veg' : 'Veg';

  return (
    <span className="diet-indicator" title={label}>
      <span className={isNonVeg ? 'diet-box diet-box-nonveg' : 'diet-box'} aria-hidden="true">
        <span className={isNonVeg ? 'diet-dot diet-dot-nonveg' : 'diet-dot'} />
      </span>
      <span>{label}</span>
    </span>
  );
}

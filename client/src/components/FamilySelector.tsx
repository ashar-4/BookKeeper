import { api } from '../api';
import type { Family } from '../types';

interface Props {
  families: Family[];
  onSelect: (family: Family) => void;
  onLogout: () => void;
}

export function FamilySelector({ families, onSelect, onLogout }: Props) {
  const handleLogout = async () => {
    await api.logout();
    onLogout();
  };

  return (
    <div className="login-screen">
      <div className="login-form family-selector">
        <h1>Expense Tracker</h1>
        <p className="subtitle">Select Family</p>
        <div className="family-list">
          {families.map((family) => (
            <button
              key={family.id}
              type="button"
              className="family-button"
              onClick={() => onSelect(family)}
            >
              {family.name}
            </button>
          ))}
        </div>
        <button type="button" className="secondary logout" onClick={handleLogout}>
          Logout
        </button>
      </div>
    </div>
  );
}

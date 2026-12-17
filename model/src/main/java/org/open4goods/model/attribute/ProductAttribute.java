package org.open4goods.model.attribute;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

public class ProductAttribute extends SourcableAttribute implements IAttribute {

	/**
	 * The name of this aggregated attribute
	 */
	private String name;

	/**
	 * The value of this aggregated attribute
	 */
	private String value;

	/**
	 * The numeric value (if any) of this aggregated attribute
	 */
	// TODO(p1, design) : remove after migration
	private Double numericValue;

	
	/**
	 * The attribute raw rawValue
	 */
	private Set<Integer> icecatTaxonomyIds = new HashSet<>();
	
	
	

	@Override
	public int hashCode() {
		return name.hashCode();
	}

	@Override
	public boolean equals(Object obj) {

		if (obj instanceof ProductAttribute) {
			return name.equals(((ProductAttribute) obj).name);
		}
		return false;
	}

        /**
         * Add a "matched" attribute, with dynamic type detection
         *
         * @param parsed Should handle language ?
         */
        public void addSourceAttribute(SourcedAttribute attr)
                        throws NumberFormatException {

                // Guard
                if (this.name == null) {
                        this.name = attr.getName();
                } else if (attr.getName() != null && !attr.getName().equals(this.name)) {
                        throw new IllegalArgumentException(
                                        "Attribute name mismatch : expected " + this.name + " but received " + attr.getName());
                }

		source.remove(attr);
		source.add(attr);

		value = bestValue();


	}

	/**
	 * 
	 * @return true if match a feature attribute
	 */
	public boolean isFeature() {
		
		if (StringUtils.isEmpty(value)) {
			return true;
		}
		return switch (value.toLowerCase()) {
		case "true" -> true;
		case "oui" -> true;
		case "yes" -> true;
		case "y" -> true;
		default -> false;
		};

	}

	/**
	 * 
	 * @return true if match a feature attribute
	 */
	public boolean isUnfeature() {
		
		if (StringUtils.isEmpty(value)) {
			return false;
		}
		return switch (value.toLowerCase()) {
		case "false" -> true;
		case "non" -> true;
		case "no" -> true;
		case "n" -> true;
		default -> false;
		};

	}
	
	
	@Override
	public String toString() {
		return name +":"+ value+   " ("+ source.size() + " source(s)";
	}

	public Double numericOrNull(String rawValue) throws NumberFormatException {
		// Trying to specialize as numeric
		final String num = rawValue.trim().replace(",", ".");
		return Double.valueOf(num);
	}

	///////////////////////////////////////
	// Getters / Setters
	///////////////////////////////////////

	@Override
	public String getName() {
		return name;
	}

	@Override
	public void setName(String name) {
		this.name = name;
	}

	@Override
	public String getValue() {
		return value;
	}

	public void setValue(String value) {
		this.value = value;
	}

//	public AttributeType getType() {
//		return type;
//	}
//
//
//	public void setType(AttributeType type) {
//		this.type = type;
//	}

//	public Set<UnindexedKeyValTimestamp> getSources() {
//		return sources;
//	}
//
//	public void setSources(Set<UnindexedKeyValTimestamp> sources) {
//		this.sources = sources;
//	}

	/**
	 * The language its sources state, as a lower-case ISO 639 code: an Icecat attribute is named in the language of
	 * its fiche (GOU-4401). Sources that state none ({@value SourcedAttribute#UNDETERMINED_LANGUAGE}) are skipped.
	 *
	 * @return {@code fr} for a name its sources give in French ({@code "FR"} or {@code "fr"}), or {@code null} when
	 *         no source states a language or when they state different ones
	 */
	@Override
	public String getLanguage() {
		String language = null;
		for (SourcedAttribute attr : source) {
			String stated = StringUtils.substringBefore(StringUtils.trimToEmpty(attr.getLanguage()).replace('_', '-'), "-")
					.toLowerCase(Locale.ROOT);
			if (stated.isEmpty() || SourcedAttribute.UNDETERMINED_LANGUAGE.equals(stated)) {
				continue;
			}
			if (language == null) {
				language = stated;
			} else if (!language.equals(stated)) {
				return null;
			}
		}
		return language;
	}

	public Double getNumericValue() {
		return numericValue;
	}

	public void setNumericValue(Double numericValue) {
		this.numericValue = numericValue;
	}

	public Set<Integer> getIcecatTaxonomyIds() {
		return icecatTaxonomyIds;
	}

	public void setIcecatTaxonomyIds(Set<Integer> icecatTaxonomyIds) {
		this.icecatTaxonomyIds = icecatTaxonomyIds;
	}

	public Set<SourcedAttribute> getSource() {
		return source;
	}

	public void setSource(Set<SourcedAttribute> source) {
		this.source = source;
	}
	
	

}
